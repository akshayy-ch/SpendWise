# Receipt scanning feasibility

Receipt scanning is the primary candidate for future AI investigation. AI development has yet to start. Categorization, anomaly detection, forecasting, and AI-generated insights are deferred.

## Proposed workflow

1. Use a pretrained OCR or document-understanding model to extract the merchant, receipt date, and total amount from an image. Evaluate line-item extraction separately as an optional extension. A first feasibility study can use pretrained models without training one from scratch.
2. Return a draft for the user to review and correct before saving. Leave missing or uncertain values editable and keep manual expense entry available when extraction fails.
3. Submit the confirmed draft through the existing expense creation workflow. Spring Boot remains responsible for authorization, financial validation, balance changes, and persistence. Extraction runs before submission, outside the financial transaction and wallet lock. [Expense creation workflow](financial-workflows.md#expense-creation-income-and-budget-alerts)

## Evaluation and privacy

Evaluate with synthetic or appropriately licensed receipts labeled with expected field values. Include different merchant layouts, multi-line totals, and images with blur, glare, shadows, skew, or cropping. Measure merchant, date, and total accuracy separately, including how often the model confuses a subtotal with the total. Track missing fields, correction effort, and latency against manual entry. If line items are evaluated, report their accuracy separately.

Receipts can contain names, addresses, and partial payment details. Prefer local processing for the study and assess any external processing boundary before using a hosted model. Send only the image data needed for extraction and avoid including account credentials or ledger history. Define consent, access controls, image retention and deletion, and logging practices before evaluating with real receipts.
