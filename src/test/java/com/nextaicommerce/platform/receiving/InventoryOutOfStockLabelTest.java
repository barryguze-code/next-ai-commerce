package com.nextaicommerce.platform.receiving;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;
class InventoryOutOfStockLabelTest {
 @Test void informationalEpisodeIsNotAQuantityMovement(){
  var row=new InventoryRepository.LedgerView(UUID.randomUUID(),UUID.randomUUID(),Instant.now(),"Product",null,null,"OUT_OF_STOCK",BigDecimal.ZERO,null,null,null,"AVAILABILITY_EVENT",null,"Available inventory reached zero across all warehouses.",null,"FINAL");
  assertThat(row.informational()).isTrue();assertThat(row.movementLabel()).isEqualTo("Out of stock · no available inventory");assertThat(row.quantityUnits()).isEmpty();assertThat(row.wholeCases()).isNull();assertThat(row.sourceLabel()).isEqualTo("Availability");assertThat(row.sourceUrl()).isNull();
 }
 @Test void physicalMovementsKeepTheirQuantityAndSource(){
  var row=new InventoryRepository.LedgerView(UUID.randomUUID(),UUID.randomUUID(),Instant.now(),"Product",null,null,"SHIPMENT",new BigDecimal("-8"),null,null,null,"AMAZON_ORDER",null,null,null,"FINAL");
  assertThat(row.informational()).isFalse();assertThat(row.quantityUnits()).isEqualTo("-8");assertThat(row.movementLabel()).isEqualTo("Order shipped");
 }
}
