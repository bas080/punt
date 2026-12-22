# Support combined syntax for recurrence definitions (#refine)

Add support for combined single-tag multi-duration recurrence syntax like `#every(12h, 2d)`.

## Details
- Parse multi-duration lists inside parentheses for `#every(...)`.
- Select the earliest / shortest duration when punting recurring tasks upon completion.
