-- Legacy timestamps retain their meaning; manual uploads identify receipt time explicitly.
ALTER TABLE supplier_inventory_imports ADD COLUMN time_basis varchar(24) NOT NULL DEFAULT 'SUPPLIER_OBSERVED'
 CHECK(time_basis IN ('SUPPLIER_OBSERVED','UPLOAD_RECEIPT'));
ALTER TABLE supplier_inventory_snapshots ADD COLUMN time_basis varchar(24) NOT NULL DEFAULT 'SUPPLIER_OBSERVED'
 CHECK(time_basis IN ('SUPPLIER_OBSERVED','UPLOAD_RECEIPT'));
-- Proposed T/Masked qty are immutable preview metadata, never active configuration until Accept.
ALTER TABLE supplier_inventory_imports ADD COLUMN proposed_settings jsonb NOT NULL DEFAULT '{}'::jsonb
 CHECK(jsonb_typeof(proposed_settings)='object');
