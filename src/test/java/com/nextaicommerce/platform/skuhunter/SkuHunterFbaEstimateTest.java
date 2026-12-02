package com.nextaicommerce.platform.skuhunter;
import org.junit.jupiter.api.Test;import java.math.*;import static org.junit.jupiter.api.Assertions.*;
class SkuHunterFbaEstimateTest {
 SkuHunterFbaEstimate.Result complete(BigDecimal cost,BigDecimal price,BigDecimal fba,BigDecimal referral,BigDecimal inbound){return SkuHunterFbaEstimate.calculate(cost,price,fba,referral,inbound,fba==null||referral==null?null:fba.add(referral),"APPROVED_PLANNING","");}
 BigDecimal d(String s){return new BigDecimal(s);}
 @Test void exactFeesAndInboundAreChargedOnceWithoutFbmParcelCost(){var r=complete(d("8"),d("25"),d("5"),d("3.75"),d("1"));assertEquals(d("7.25"),r.profit());assertTrue(r.missing().isEmpty());}
 @Test void missingFbaFeeRemainsUnknownRatherThanZeroOrFbmForecast(){var r=complete(d("8"),d("25"),null,d("3.75"),d("1"));assertNull(r.profit());assertTrue(r.missing().contains("Amazon FBA fulfillment fee"));}
 @Test void missingExactPriceBlocksCalculation(){assertNull(complete(d("8"),null,d("5"),d("3.75"),d("1")).profit());}
 @Test void aGenuineLossIsNotHidden(){assertEquals(d("-1.75"),complete(d("8"),d("16"),d("5"),d("3.75"),d("1")).profit());}
 @Test void otherAmazonFeesAreNotDiscardedOrChargedTwice(){var r=SkuHunterFbaEstimate.calculate(d("8"),d("25"),d("5"),d("3.75"),d("1"),d("10"),"APPROVED_PLANNING","");assertEquals(d("1.25"),r.otherFees());assertEquals(d("6.00"),r.profit());}
 @Test void legacyMissingTotalIsNotAssumedComplete(){var r=SkuHunterFbaEstimate.calculate(d("8"),d("25"),d("5"),d("3.75"),d("1"));assertNull(r.profit());assertTrue(r.missing().contains("Complete Amazon fee total"));}
 @Test void observedOutlierPreservesPurposeAndWarning(){var r=SkuHunterFbaEstimate.calculate(d("5.39"),d("69.36"),d("5.33"),d("10.40"),d("1"),d("15.73"),"OBSERVED_REFERENCE","Outlier, not recommended");assertEquals(d("47.24"),r.profit());assertEquals("OBSERVED_REFERENCE",r.priceBasis());assertEquals("Outlier, not recommended",r.priceWarning());}
 @Test void inconsistentTotalBlocksProfit(){assertNull(SkuHunterFbaEstimate.calculate(d("8"),d("25"),d("5"),d("3.75"),d("1"),d("8"),"APPROVED_PLANNING","").profit());}
}

