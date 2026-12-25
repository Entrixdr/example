# Recognized text used as test fixtures

The JSON files here are what an on-device text recognizer returned for photos of shelf tags: text and
positions. They are recognizer output, not photos, and no photo is stored in this repository.

The photos were contributed to Open Prices:

> Open Prices contributors, https://prices.openfoodfacts.org, ODbL / CC BY-SA 4.0

## Format

`tags/<photo>.json` holds one image: `width`, `height` and `lines`; each line has `text`, `box`
(`[left, top, right, bottom]` in pixels) and `words` with the same two fields.

`tags/truth.json` holds what a person reads on each photo:

- `box`: the tag; `price`: what anyone pays, in cents or pence, `null` when the photo does not show it
- `member`, `regular`, `multi`: card price, former price, and offer as `[quantity, total]`
- `name`, `size`, `unit`: as printed, with every printed unit price listed
- `counted`: false for tags that are cut off, unreadable to a person, or not listed in Open Prices.
  Missing those is not an error. Reading one wrongly still is.

Photos with `_uk` in the name were taken in the UK, as were `tag_12376_0` and `tag_12710_0`. `tag_uk63756_0` is part of a till receipt with
nothing but product lines, kept to check that a receipt gives no shelf tags.

`tags/other/` holds the same kind of file for some of the same photos, read by a different recognizer
that makes other mistakes (words run together, signs read as digits). Prices there are often unreadable;
the point is that nothing wrong is ever reported as certain.
