#!/usr/bin/env python3
"""Build the product list that ships inside the app.

Input is the two official Open Food Facts bulk files (two downloads, no API calls):
  https://huggingface.co/datasets/openfoodfacts/product-database/resolve/main/food.parquet
  https://static.openfoodfacts.org/data/en.openfoodfacts.org.products.csv.gz

The Parquet file has the full allergen lists and the English ingredients, but leaves out several thousand
products, many of them popular. Those are filled in from the CSV, whose allergen column only holds what people
typed in by hand: the app reads the ingredients text as well, so it does not rely on that column.

  pip install pyarrow
  python3 tools/build_products.py food.parquet products.csv.gz app/src/main/assets/products.bin

The result is a gzipped SQLite file. It is a database derived from Open Food Facts and is available under the ODbL 1.0:
https://opendatacommons.org/licenses/odbl/1-0/
"""
import csv
import gzip
import os
import re
import shutil
import sqlite3
import sys
import tempfile

import pyarrow.parquet as pq

COUNTRIES = {"en:united-kingdom", "en:ireland"}
COLUMNS = [
    "code", "product_name", "brands", "quantity", "lang", "countries_tags", "categories_tags", "ingredients_text",
    "allergens_tags", "traces_tags", "ingredients_analysis_tags", "labels_tags", "additives_tags", "nutriscore_grade",
    "nova_group", "nutriments", "unique_scans_n", "obsolete",
]
NUTRIENTS = {"sugars": "sugars", "salt": "salt", "saturated-fat": "saturated_fat", "fiber": "fiber", "proteins": "protein"}
SCHEMA_VERSION = 1
UNINFORMATIVE = ("-unknown", "en:palm-oil")


def by_language(texts, lang):
    """(text, language), English first, then the product's main language, then whatever there is."""
    found = {t["lang"]: t["text"].strip() for t in texts or [] if t.get("text") and t["text"].strip()}
    for want in ("en", lang, "main"):
        if found.get(want):
            return found[want], (lang if want == "main" else want)
    for key, text in found.items():
        return text, key
    return None, None


def check_digit_ok(code):
    if not (code.isdigit() and len(code) in (8, 12, 13, 14)):
        return False
    digits = [int(c) for c in code]
    total = sum(d * (3 if i % 2 == 0 else 1) for i, d in enumerate(reversed(digits[:-1])))
    return (10 - total % 10) % 10 == digits[-1]


def nutrition(items):
    out = dict.fromkeys(NUTRIENTS.values())
    for n in items or []:
        key = NUTRIENTS.get(n["name"])
        value = n.get("100g")
        if key and value is not None and 0 <= value <= 100:
            out[key] = round(float(value), 2)
    return out


def tags(values):
    return ",".join(values or []) or None


def from_parquet(path):
    for batch in pq.ParquetFile(path).iter_batches(batch_size=4000, columns=COLUMNS):
        countries = batch.column("countries_tags").to_pylist()
        keep = [i for i, c in enumerate(countries) if c and COUNTRIES & set(c)]
        for p in batch.take(keep).to_pylist() if keep else ():
            p["product_name"], _ = by_language(p["product_name"], p["lang"])
            p["ingredients"], p["ingredients_lang"] = by_language(p["ingredients_text"], p["lang"])
            p["nutrition"] = nutrition(p["nutriments"])
            yield p


def from_csv(path):
    csv.field_size_limit(10**9)
    split = lambda v: [t for t in v.split(",") if t]
    number = lambda v: float(v) if v else None
    with gzip.open(path, "rt", encoding="utf-8", errors="replace", newline="") as f:
        reader = csv.reader(f, delimiter="\t", quoting=csv.QUOTE_NONE)
        header = next(reader)
        at = {c: i for i, c in enumerate(header)}
        for r in reader:
            if len(r) != len(header) or not COUNTRIES & set(r[at["countries_tags"]].split(",")):
                continue
            get = lambda c: r[at[c]].strip()
            yield {
                "code": get("code"), "product_name": get("product_name"), "brands": get("brands"),
                "quantity": get("quantity"), "obsolete": False, "ingredients": get("ingredients_text") or None,
                # The CSV does not say which language the text is in. The app works it out.
                "ingredients_lang": None, "categories_tags": split(get("categories_tags")),
                "allergens_tags": split(get("allergens")), "traces_tags": split(get("traces_tags")),
                "ingredients_analysis_tags": split(get("ingredients_analysis_tags")),
                "labels_tags": split(get("labels_tags")), "additives_tags": split(get("additives_tags")),
                "nutriscore_grade": get("nutriscore_grade"), "nova_group": int(number(get("nova_group")) or 0) or None,
                "nutrition": nutrition([{"name": k, "100g": number(get(k + "_100g"))} for k in NUTRIENTS]),
                "unique_scans_n": int(number(get("unique_scans_n")) or 0),
            }


def main(parquet, bulk_csv, target):
    work = os.path.join(tempfile.mkdtemp(), "products.db")
    db = sqlite3.connect(work)
    # The barcode is stored as a number, so 12-digit, 13-digit and zero-padded forms of one code are the same row.
    db.executescript(
        f"""
        PRAGMA page_size = 4096;
        PRAGMA user_version = {SCHEMA_VERSION};
        CREATE TABLE product (
            code INTEGER PRIMARY KEY, name TEXT NOT NULL, brand TEXT, quantity TEXT,
            ingredients TEXT, ingredients_lang TEXT, allergens TEXT, traces TEXT, analysis TEXT, labels TEXT,
            additives TEXT, categories TEXT, nutri_score TEXT, nova INTEGER,
            sugars REAL, salt REAL, saturated_fat REAL, fiber REAL, protein REAL
        );
        CREATE TABLE category (id INTEGER PRIMARY KEY, tag TEXT NOT NULL UNIQUE);
        CREATE TABLE in_category (category INTEGER NOT NULL, scans INTEGER NOT NULL, code INTEGER NOT NULL,
            PRIMARY KEY (category, scans DESC, code)) WITHOUT ROWID;
        """
    )
    codes, category_ids, filled = set(), {}, 0
    for source, products in (("parquet", from_parquet(parquet)), ("csv", from_csv(bulk_csv))):
        for p in products:
            code = (p["code"] or "").strip()
            grade = p["nutriscore_grade"] if p["nutriscore_grade"] in list("abcde") else None
            useful = p["ingredients"] or grade or p["nova_group"] or p["allergens_tags"] or p["traces_tags"]
            # Codes starting with 2 are printed in-store for weighed items and mean something else in every shop.
            in_store = len(code) == 13 and code.startswith("2")
            if p["obsolete"] or not p["product_name"] or not useful or in_store or not check_digit_ok(code):
                continue
            if int(code) in codes:
                continue
            codes.add(int(code))
            filled += source == "csv"
            categories = [t for t in p["categories_tags"] or [] if t.startswith("en:")]
            analysis = [t for t in p["ingredients_analysis_tags"] or [] if not any(u in t for u in UNINFORMATIVE)]
            n = p["nutrition"]
            db.execute(
                "INSERT INTO product VALUES (" + ",".join("?" * 19) + ")",
                (
                    int(code), re.sub(r"\s+", " ", p["product_name"])[:120],
                    (p["brands"] or "").split(",")[0].strip()[:60] or None, (p["quantity"] or "").strip()[:40] or None,
                    re.sub(r"\s+", " ", p["ingredients"]) if p["ingredients"] else None, p["ingredients_lang"],
                    tags(p["allergens_tags"]), tags(p["traces_tags"]), tags(analysis), tags(p["labels_tags"]),
                    tags(p["additives_tags"]), tags(categories), grade, p["nova_group"],
                    n["sugars"], n["salt"], n["saturated_fat"], n["fiber"], n["protein"],
                ),
            )
            # Swaps are only suggested from products people actually come across.
            scans = p["unique_scans_n"] or 0
            if scans >= 2:
                for t in categories:
                    if t not in category_ids:
                        category_ids[t] = len(category_ids) + 1
                        db.execute("INSERT INTO category VALUES (?,?)", (category_ids[t], t))
                    db.execute("INSERT OR IGNORE INTO in_category VALUES (?,?,?)", (category_ids[t], scans, int(code)))
    db.commit()
    db.execute("VACUUM")
    db.close()
    pack(work, target)
    print(
        f"{len(codes)} products, {filled} of them from the CSV, "
        f"{os.path.getsize(work) / 1e6:.1f} MB on the phone, {os.path.getsize(target) / 1e6:.1f} MB in the app"
    )
    shutil.rmtree(os.path.dirname(work))


def pack(database, target):
    os.makedirs(os.path.dirname(target) or ".", exist_ok=True)
    # mtime=0 keeps the file identical when the data is.
    with open(database, "rb") as src, open(target, "wb") as raw, gzip.GzipFile("", "wb", 9, raw, mtime=0) as out:
        shutil.copyfileobj(src, out)


if __name__ == "__main__":
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
