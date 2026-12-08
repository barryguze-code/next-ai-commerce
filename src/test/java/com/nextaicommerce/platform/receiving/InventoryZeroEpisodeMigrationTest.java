package com.nextaicommerce.platform.receiving;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

/** Source guardrails complement the canonical rolled-back SQL behavior fixture. */
class InventoryZeroEpisodeMigrationTest {
    private String sql() throws Exception {
        return Files.readString(Path.of("src/main/resources/db/migration/V171__inventory_zero_episode_lifecycle.sql"));
    }
    @Test void annotationLifecycleCannotRewriteStockReservationsOrImmutableEvents() throws Exception {
        String sql=sql().toUpperCase(Locale.ROOT);
        for(String table:new String[]{"INVENTORY_LEDGER_ENTRIES","ORDER_INVENTORY_RESERVATIONS","INVENTORY_OUT_OF_STOCK_EVENTS"}) {
            assertThat(sql).doesNotContain("UPDATE "+table,"DELETE FROM "+table);
        }
        assertThat(sql).doesNotContain("CREATE OR REPLACE FUNCTION INVENTORY_AVAILABLE_SNAPSHOT",
            "SECURITY DEFINER","DISABLE ROW LEVEL SECURITY","NO FORCE ROW LEVEL SECURITY");
        assertThat(sql).contains("FORCE ROW LEVEL SECURITY","WITH(SECURITY_INVOKER=TRUE)",
            "REFERENCES INVENTORY_OUT_OF_STOCK_EVENTS(TENANT_ID,ACCOUNT_CATALOG_ITEM_ID,ID)");
    }
    @Test void episodeIsItemWideAndCancellationIsProvisionalAndTransactionScoped() throws Exception {
        String sql=sql();
        assertThat(sql).contains("inventory_zero_one_open_episode ON inventory_zero_episodes(tenant_id,account_catalog_item_id)",
            "episode.event_id IS NULL AND old_quantity>0 AND new_quantity<=0",
            "AND closed_at IS NULL FOR UPDATE", "line_id uuid NOT NULL", "transaction_id=txid_current()",
            "coalesce(fact.physical_delta,0)<0", "AND NOT permanent AND NOT coalesce(fact.shipped,false)");
        assertThat(sql).contains("WHERE entry_type<>'RESERVATION_RELEASED'", "AND episode.event_id=event.id AND episode.hidden");
        // No migration-time historical event classification/backfill.
        assertThat(sql).doesNotContain("INSERT INTO inventory_zero_episodes SELECT", "UPDATE inventory_out_of_stock_events");
    }
    @Test void auditFactsPrecedeImmediateCallbacksAndPartialShipmentUsesExactLineEvidence() throws Exception {
        String sql=sql();
        assertThat("inventory_0_zero_reservation_fact").isLessThan("inventory_available_changed");
        assertThat(sql).contains("CREATE TRIGGER inventory_0_zero_reservation_fact AFTER",
            "CREATE TRIGGER inventory_0_zero_amazon_line AFTER UPDATE OF quantity_shipped",
            "CREATE TRIGGER inventory_0_zero_shopify_line AFTER UPDATE OF success_checkpoint",
            "NEW.quantity_shipped>OLD.quantity_shipped", "jsonb_each(NEW.success_checkpoint)",
            "link.line_id=NEW.id", "link.order_id=linked.order_id AND link.line_id=linked.line_id");
        assertThat(sql).doesNotContain("current_quantity-unfulfilled_quantity", "PARTIALLYSHIPPED','");
    }
}
