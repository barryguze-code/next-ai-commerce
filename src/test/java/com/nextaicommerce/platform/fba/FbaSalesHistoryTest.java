package com.nextaicommerce.platform.fba;
import java.time.*;import java.util.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class FbaSalesHistoryTest {
 @Test void oldSalesAreNotNeverSoldAndMissingEvidenceIsNotZero(){
  Instant now=Instant.parse("2026-11-28T12:00:00Z");
  var evidence=new FbaFulfilledDemand.Evidence(now,List.of(new FbaFulfilledDemand.Line("old",now.minus(Duration.ofDays(600)),2,true,false),new FbaFulfilledDemand.Line("uncertain",now.minusSeconds(10),null,false,false)));
  var history=FbaFulfilledDemand.histories(List.of("old","uncertain","new"),evidence);
  assertEquals("RECORDED_SALES",history.get("old").state());assertEquals(2,history.get("old").fulfilledUnits());
  assertEquals("UNKNOWN",history.get("uncertain").state());assertEquals("NO_RECORDED_SALES",history.get("new").state());
  assertEquals(now.minus(Duration.ofDays(600)),history.get("new").from());assertEquals(now,history.get("new").through());
 }
 @Test void absentStoreHistoryCannotProveNoSales(){var history=FbaFulfilledDemand.histories(List.of("new"),new FbaFulfilledDemand.Evidence(Instant.now(),List.of()));assertEquals("UNKNOWN",history.get("new").state());assertNull(history.get("new").from());}
 @Test void knownSaleRemainsRecordedWhenAnotherLineIsUnresolved(){var now=Instant.now();var history=FbaFulfilledDemand.histories(List.of("sku"),new FbaFulfilledDemand.Evidence(now,List.of(new FbaFulfilledDemand.Line("sku",now,1,true,false),new FbaFulfilledDemand.Line("sku",now,null,false,false))));assertEquals("RECORDED_SALES",history.get("sku").state());}
}
