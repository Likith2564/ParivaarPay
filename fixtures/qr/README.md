# QR parser fixtures

Golden vectors for `mobile/shared/.../domain/qr/QrParser` (PRODUCT.md §8.4,
F-PAY-03) and any future parser (e.g. iOS). Each case is a pair:

- `<name>.txt` — the raw scanned QR payload (UTF-8, one payload per file)
- `<name>.json` — expected result:

```json
{
  "kind": "PARSED",
  "payeeVpa": "sharma.store@okaxis",
  "payeeName": "Sharma General Store",
  "amountPaise": 120000,
  "minAmountPaise": null,
  "isMerchant": true,
  "merchantCode": "5411",
  "txnRef": "TXN123",
  "note": "Groceries",
  "format": "UPI_URI"
}
```

`kind` is `PARSED`, `NOT_UPI`, or `INVALID` (with a stable `reason` code and
no user-facing text). Optional fields are omitted or `null`; goldens include
nulls for readability.

## Committed vectors (synthetic, 15)

Loaded automatically by `QrFixturesTest` on the JVM target; any mismatch fails
`./gradlew :shared:allTests`.

| Vector | Purpose |
|---|---|
| `upi_static` | UPI URI static shop QR with merchant code, `tr`, `tn` |
| `upi_dynamic_amount` | UPI URI with `am`, `mam`, `mc`, `tid`, `tr`, `tn` |
| `upi_person_mc_0000` | Person QR (`mc=0000`) parsed as non-merchant |
| `upi_missing_pn` | Missing `pn` falls back to VPA local part |
| `upi_lowercase_scheme` | Case-insensitive `UPI://PAY` scheme |
| `upi_invalid_vpa` | Malformed VPA rejected (`INVALID invalid_pa`) |
| `upi_missing_pa` | Missing `pa` rejected (`INVALID missing_pa`) |
| `upi_wrong_currency` | Non-INR `cu` rejected (`INVALID invalid_currency`) |
| `upi_invalid_amount` | Zero/non-numeric `am` rejected (`INVALID invalid_amount`) |
| `upi_duplicate_pa` | Duplicate `pa` rejected (`INVALID duplicate_param`) |
| `not_upi_text` | Plain text QR -> `NOT_UPI` |
| `emv_malformed` | Truncated EMVCo TLV -> `INVALID` |
| `emv_no_upi` | EMVCo payload without UPI merchant account info -> `INVALID` |
| `bharatqr_merchant` | BharatQR/EMVCo merchant payload (synthetic layout) |
| `bharatqr_person` | EMVCo person payload without merchant code |

## Real-world samples still needed [VERIFY]

The EMVCo/BharatQR TLV layout (which merchant-account-info tag in 26..51
carries the UPI VPA) is marked **[VERIFY]** in PRODUCT.md §8.4. The committed
EMVCo vectors are synthetic and prove parser consistency, not real-world
coverage.

Before the M2 exit gate / M4 pilot, collect 10 real printed QR codes (kirana
shops, pharmacies, personal UPI QRs, one BharatQR sticker if available):

1. Record the decoded payload string only; do not commit photos or personal
   phone numbers.
2. Add `<name>.txt` + `<name>.json` using the same schema (replace synthetic
   BharatQR vectors or keep them as `bharatqr_synthetic_*`).
3. Run `./gradlew :shared:allTests`.
4. If a real QR uses a TLV tag the parser does not handle, extend
   `QrParser.parseEmvCo` (tests first) rather than special-casing screens.
