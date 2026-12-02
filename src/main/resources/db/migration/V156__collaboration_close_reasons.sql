-- No backfill: historic closed records have no invented completion reason.
ALTER TABLE collaboration_reviews ADD COLUMN close_reason varchar(24)
 CHECK(close_reason IN ('COMPLETED','UNRESOLVED','AMAZON_APPROVAL','INVOICE_NEEDED'));
ALTER TABLE collaboration_tasks ADD COLUMN close_reason varchar(24)
 CHECK(close_reason IN ('COMPLETED','UNRESOLVED'));
ALTER TABLE platform_product_discussions ADD COLUMN close_reason varchar(24)
 CHECK(close_reason IN ('COMPLETED','UNRESOLVED'));
