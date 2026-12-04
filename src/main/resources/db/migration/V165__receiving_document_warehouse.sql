-- Add document destination only. Existing ledger, receipts and locations are never reassigned.
ALTER TABLE receiving_documents ADD COLUMN warehouse_id uuid;
ALTER TABLE receiving_documents ADD CONSTRAINT receiving_documents_warehouse_fk
 FOREIGN KEY(tenant_id,warehouse_id) REFERENCES warehouses(tenant_id,id);
CREATE INDEX receiving_documents_warehouse_idx ON receiving_documents(tenant_id,warehouse_id)
 WHERE removed_at IS NULL;
