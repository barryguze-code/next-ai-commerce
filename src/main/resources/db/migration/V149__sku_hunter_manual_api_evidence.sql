-- Owner-requested, bounded manual SP-API reads are evidence, not an Amazon write queue.
-- Preserve the existing provenance types and all tenant/store/freshness safeguards.
ALTER TABLE sku_hunter_offer_checks
 DROP CONSTRAINT sku_hunter_offer_checks_evidence_type_check,
 ADD CONSTRAINT sku_hunter_offer_checks_evidence_type_check
 CHECK(evidence_type IN ('MANUAL_SELLER_CENTRAL','IMPORTED_FULL_REPORT','MANUAL_SP_API'));
