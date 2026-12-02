package com.nextaicommerce.platform.skuhunter;
import java.math.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class SkuHunterCurrentRatePlanningTest {
 @Test void knownExtraCostsAreIncludedExactlyOnce(){var r=SkuHunterEstimates.currentRatePlanning(new BigDecimal("4"),2,new BigDecimal("10"),new BigDecimal("2.50"),new BigDecimal(".30"),"PLATFORM_GROCERY",null,false);assertEquals(new BigDecimal("2.50"),r.extras());assertEquals(new BigDecimal("20.50"),r.landed());}
 @Test void unknownExtrasUseOnlyExplicitExcludedCostScenario(){var r=SkuHunterEstimates.currentRatePlanning(new BigDecimal("4"),2,new BigDecimal("10"),null,new BigDecimal(".30"),"PLATFORM_GROCERY",null,true);assertEquals(new BigDecimal("0.00"),r.extras());assertEquals(new BigDecimal("18.00"),r.landed());assertNotNull(r.profit());}
 @Test void costClassPlaceholderCannotCreateHeavyPackProfit(){var r=SkuHunterEstimates.heldPackageEstimate(new BigDecimal("3.06"),12);assertEquals(new BigDecimal("36.72"),r.productCost());assertNull(r.shipping());assertNull(r.price());assertNull(r.profit());assertTrue(r.missing().getFirst().contains("Split-parcel"));}
}
