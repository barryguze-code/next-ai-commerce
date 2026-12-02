-- Immutable producer planning inputs; never carrier quotes or verified physical packout.
ALTER TABLE sku_hunter_candidate_costs
 ADD COLUMN forecast_price numeric(16,2),
 ADD COLUMN forecast_shipping numeric(16,2),
 ADD COLUMN forecast_extras numeric(16,2),
 ADD COLUMN forecast_rate_effective date,
 ADD COLUMN forecast_model varchar(80),
 ADD COLUMN forecast_currency varchar(3),
 ADD COLUMN forecast_source text,
 ADD COLUMN forecast_asof date,
 ADD COLUMN forecast_confidence varchar(24),
 ADD COLUMN forecast_assumptions text,
 ADD CONSTRAINT sku_hunter_forecast_complete CHECK (
  (forecast_price IS NULL AND forecast_shipping IS NULL AND forecast_extras IS NULL AND forecast_rate_effective IS NULL AND forecast_model IS NULL AND forecast_currency IS NULL AND forecast_source IS NULL AND forecast_asof IS NULL AND forecast_confidence IS NULL AND forecast_assumptions IS NULL)
  OR (forecast_price IS NOT NULL AND forecast_price>0 AND forecast_shipping IS NOT NULL AND forecast_shipping>=0
   AND forecast_extras IS NOT NULL AND forecast_extras>=0 AND forecast_rate_effective IS NOT NULL
   AND forecast_model IS NOT NULL AND forecast_model='PLATFORM_GROCERY_LANDED_MARKUP_V1'
   AND forecast_currency IS NOT NULL AND forecast_currency='USD'
   AND forecast_source IS NOT NULL AND length(btrim(forecast_source))>0 AND forecast_asof IS NOT NULL
   AND forecast_confidence IS NOT NULL AND forecast_confidence IN ('LOW','MEDIUM','HIGH')
   AND forecast_assumptions IS NOT NULL AND length(btrim(forecast_assumptions))>0
   AND package_basis='PLANNING_FIT' AND jsonb_array_length(package_names)>0
)
 );
