-- Packed shipment weight is separate from the reusable package profile's default.
-- Existing assignments stay unknown; no measurements are backfilled.
ALTER TABLE shipping_order_packages
 ADD COLUMN packed_weight NUMERIC(19,4),
 ADD COLUMN packed_weight_unit VARCHAR(16),
 ADD CONSTRAINT shipping_order_packages_packed_weight_check CHECK (
  (packed_weight IS NULL AND packed_weight_unit IS NULL)
  OR (packed_weight IS NOT NULL AND packed_weight_unit IS NOT NULL
      AND packed_weight > 0 AND packed_weight <> 'NaN'::numeric
      AND packed_weight_unit IN ('oz','g'))
 );
