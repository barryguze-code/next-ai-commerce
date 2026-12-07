# Profit Truth Architecture

Profit is an operational result, not a single editable number. Next AI Commerce will preserve every
source amount and progressively replace estimates with actual charges without rewriting history.

## Order profit formula

Recognized product revenue minus marketplace fees, landed COGS, outbound shipping, shipping
supplies, refunds, credits, and later carrier adjustments equals order contribution profit. Bundle
COGS is the sum of every mapped account-catalogue component multiplied by its marketplace quantity
and the inventory cost layer actually fulfilled.

## Accuracy ladder

1. **Estimate** — SKU defaults provide expected outbound shipping and a default supply recipe.
2. **Planned** — the fulfillment workflow records the chosen package and carrier quote.
3. **Actual** — the purchased label charge and supplies actually consumed become the order truth.
4. **Reconciled** — carrier adjustments, marketplace settlements, refunds, and credits finalize profit.

Actual values take precedence in calculations, but estimates and earlier versions remain auditable.
Every amount should retain its source, currency, effective time, recorded time, and confidence state.

## Low-effort inputs

- Marketplace SKUs may define a default shipping estimate and supply recipe.
- Supplies such as insulated envelopes, boxes, coolant, and dry ice belong to a reusable supply
  catalogue with effective-dated costs.
- Packing asks only the questions needed for the current order and remembers reusable answers.
- Profit can appear before every input is complete, with a quiet Estimated, Actual, or Reconciled
  state instead of forcing the user through a large setup process.

Future FedEx and UPS integrations will provide quotes, purchased-label charges, voids, refunds, and
post-shipment adjustments. Carrier data will enrich the same order cost records rather than create a
second profit model.

## Data boundaries for implementation

- SKU shipping defaults and supply recipes are tenant/store-owned configuration.
- Order fulfillment costs are immutable, order-owned snapshots.
- Inventory COGS comes from the received cost layer allocated to the order.
- Marketplace fees and financial settlements retain their Amazon or Walmart source identity.
- Carrier adjustments append corrections; they never overwrite the original label transaction.


## Unsaved FBM package planning estimates

For a new FBM SKU with no saved/default/recipe/historical package choice, use the account’s current priced USD packages without a SKU Hunter dependency. Sum each mapped component’s master-case volume divided by units per case, multiplied by the SKU’s mapped each quantity; add a 25% planning space allowance. Select the smallest measured package volume covering this amount. Known refrigerated/frozen or mixed storage research constrains the measured-volume branch; it does not validate cold-chain suitability.

If the volume exceeds every suitable measured package, estimate the number of largest-package parcels with ceiling division, up to the existing 50-package limit. Missing measurements or an unavailable volume/storage match uses the highest current priced account-package rate as a conservative one-parcel allowance. This is neither a carrier quote nor a cost ceiling; fit, gross weight, coolant and the actual parcel count remain unverified. Missing/ambiguous rates or currency stay unknown.

Shipping amounts and dependent profit retain explicit estimate provenance and amber presentation, including negative estimates with their minus sign. Saving confirms the entered costs, not physical fit. No automatic package selection is persisted. Saved choices take precedence; other missing financial inputs remain Pending. FBA and historical order calculations are unchanged.
