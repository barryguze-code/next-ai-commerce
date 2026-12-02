package com.nextaicommerce.platform.skuhunter;
import org.junit.jupiter.api.Test;import java.math.*;import static org.junit.jupiter.api.Assertions.*;
class SkuHunterEstimateTest {
 BigDecimal d(String s){return new BigDecimal(s);}
 SkuHunterEstimate.Inputs input(String cost,String ship,String extra,String markup){return new SkuHunterEstimate.Inputs(d(cost),1,ship==null?null:d(ship),extra==null?null:d(extra),markup==null?null:d(markup),"PLATFORM_GROCERY",null,true,true,false,false);}
 @Test void markupIsOnLandedAfterFeesNotSalesMargin(){var r=SkuHunterEstimate.calculate(input("20","10","1",".30"));assertEquals(d("31.00"),r.landed());assertEquals(d("9.30"),r.targetProfit());assertEquals(d("47.42"),r.price());assertEquals(d("9.31"),r.profit());}
 @Test void exactFifteenDollarsUsesEightPercent(){var r=SkuHunterEstimate.calculate(input("10","0","0",".38"));assertEquals(d("15.00"),r.price());assertEquals(d("1.20"),r.referralFee());assertEquals(d("3.80"),r.profit());}
 @Test void crossingTierSolvesAgainAtFifteenPercent(){var r=SkuHunterEstimate.calculate(input("10","0","0",".381"));assertEquals(d("16.25"),r.price());assertEquals(d("2.44"),r.referralFee());assertTrue(r.profit().compareTo(r.targetProfit())>=0);}
 @Test void missingInputsNeverBecomeZero(){var r=SkuHunterEstimate.calculate(input("3.50",null,null,null));assertFalse(r.complete());assertNull(r.price());assertNull(r.profit());assertEquals(d("3.50"),r.productCost());assertTrue(r.missing().contains("Approved markup target"));}
 @Test void coldChainMustHaveValidatedPackout(){var i=new SkuHunterEstimate.Inputs(d("3"),2,d("12"),d("1"),d(".30"),"PLATFORM_GROCERY",null,true,true,true,false);assertFalse(SkuHunterEstimate.calculate(i).complete());}
 @Test void shippingExtrasAreChargedOncePerSoldSku(){var i=new SkuHunterEstimate.Inputs(d("2"),4,d("10"),d("1"),d(".30"),"PLATFORM_GROCERY",null,true,true,false,false);var r=SkuHunterEstimate.calculate(i);assertEquals(d("8.00"),r.productCost());assertEquals(d("19.00"),r.landed());}
 @Test void noImplicitTargetInheritanceOrFeeBasis(){var i=new SkuHunterEstimate.Inputs(d("2"),4,d("10"),d("1"),null,"UNKNOWN",null,true,true,false,false);var r=SkuHunterEstimate.calculate(i);assertFalse(r.complete());assertTrue(r.missing().contains("Referral fee basis"));}
 @Test void validatedExactRateCanBeUsedWithoutGroceryAssumption(){var i=new SkuHunterEstimate.Inputs(d("20"),1,d("10"),d("1"),d(".30"),"EXACT_RATE",d(".10"),true,true,false,false);assertEquals(d("44.78"),SkuHunterEstimate.calculate(i).price());}
 @Test void manyCentValuesAlwaysMeetTargetAcrossTier(){for(int cents=1;cents<3000;cents++){var i=new SkuHunterEstimate.Inputs(BigDecimal.valueOf(cents,2),1,d("0"),d("0"),d(".30"),"PLATFORM_GROCERY",null,true,true,false,false);var r=SkuHunterEstimate.calculate(i);assertTrue(r.profit().compareTo(r.targetProfit())>=0);}}
 @Test void onlyVerifiedImageLocationsAreRendered(){assertNull(SkuHunterEstimates.safeImage("javascript:alert(1)"));assertNull(SkuHunterEstimates.safeImage("https://evil.test/p.png"));assertEquals("https://m.media-amazon.com/images/a.jpg",SkuHunterEstimates.safeImage("https://m.media-amazon.com/images/a.jpg"));}
}
