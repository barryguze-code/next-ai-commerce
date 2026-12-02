-- Preserve full ASIN fee totals and the purpose of their exact price basis.
-- Existing rows remain without a known total; no historical amount/purpose is fabricated.
ALTER TABLE sku_hunter_fba_fee_snapshots
 ADD COLUMN total_fee numeric(16,2),
 ADD COLUMN price_basis varchar(24) NOT NULL DEFAULT 'UNSPECIFIED',
 ADD COLUMN price_warning text NOT NULL DEFAULT '',
 ADD CONSTRAINT sku_hunter_fee_price_basis CHECK(price_basis IN ('UNSPECIFIED','OBSERVED_REFERENCE','APPROVED_PLANNING')),
 ADD CONSTRAINT sku_hunter_fee_total CHECK(total_fee IS NULL OR (total_fee>=fulfillment_fee+referral_fee AND price_basis<>'UNSPECIFIED'));
