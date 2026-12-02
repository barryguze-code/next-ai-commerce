-- Preserve the producer confidence label; no snapshot or owner data changes.
ALTER TABLE sku_hunter_candidate_costs DROP CONSTRAINT sku_hunter_forecast_complete,
ADD CONSTRAINT sku_hunter_forecast_complete CHECK (
  (forecast_price IS NULL AND forecast_shipping IS NULL AND forecast_extras IS NULL AND forecast_rate_effective IS NULL AND forecast_model IS NULL AND forecast_currency IS NULL AND forecast_source IS NULL AND forecast_asof IS NULL AND forecast_confidence IS NULL AND forecast_assumptions IS NULL)
  OR (forecast_price IS NOT NULL AND forecast_price>0 AND forecast_shipping IS NOT NULL AND forecast_shipping>=0
   AND forecast_extras IS NOT NULL AND forecast_extras>=0 AND forecast_rate_effective IS NOT NULL
   AND forecast_model IS NOT NULL AND forecast_model='PLATFORM_GROCERY_LANDED_MARKUP_V1'
   AND forecast_currency IS NOT NULL AND forecast_currency='USD'
   AND forecast_source IS NOT NULL AND length(btrim(forecast_source))>0 AND forecast_asof IS NOT NULL
   AND forecast_confidence IS NOT NULL AND forecast_confidence IN ('LOW','LOW_TO_MODERATE','MEDIUM','HIGH')
   AND forecast_assumptions IS NOT NULL AND length(btrim(forecast_assumptions))>0
   AND package_basis='PLANNING_FIT' AND jsonb_array_length(package_names)>0
)
 );

