# Receipt fixtures

Text and word boxes that the on-device text recognizer returned for photographed receipts. These files are
recognizer output, not the photos, and keep the recognizer's mistakes on purpose.

The photos come from Open Prices contributors, https://prices.openfoodfacts.org, ODbL / CC BY-SA 4.0. The file name
holds the Open Prices proof number, with "uk" in front for receipts from British shops.

What each receipt really says is in `HeldOutReceipts.kt`, copied from the photos by eye.

Removed before saving: everything from the payment section down, phone numbers, card and member numbers, cashier names,
operator and transaction numbers, dates and times, and in most files the shop's heading.

Format: `{"width","height","lines":[{"text","box":[left,top,right,bottom],"words":[{"text","box"}]}]}` in pixels of the
upright photo.
