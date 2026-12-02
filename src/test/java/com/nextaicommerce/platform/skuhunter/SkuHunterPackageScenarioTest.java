package com.nextaicommerce.platform.skuhunter;
import java.math.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class SkuHunterPackageScenarioTest {
 BigDecimal d(String s){return new BigDecimal(s);}
 SkuHunterEstimate.Inputs input(BigDecimal extras){return new SkuHunterEstimate.Inputs(d("6.10"),2,d("14.17"),extras,d(".30"),"PLATFORM_GROCERY",null,false,false,true,false);}
 @Test void producerPriceIsPreservedAndProfitCalculatedForward(){var r=SkuHunterEstimate.forecastAtPrice(input(d("0")),d("40.35"));assertEquals(d("12.20"),r.productCost());assertEquals(d("26.37"),r.landed());assertEquals(d("40.35"),r.price());assertEquals(d("6.05"),r.referralFee());assertEquals(d("7.93"),r.profit());}
 @Test void suppliedPriceIsNotSilentlyReplacedByMarkupSolver(){var r=SkuHunterEstimate.forecastAtPrice(input(d("0")),d("39.00"));assertEquals(d("39.00"),r.price());assertEquals(d("6.78"),r.profit());assertTrue(r.profit().compareTo(r.targetProfit())<0);}
 @Test void lowObservedPriceWouldRetainLossNotFabricatePositiveProfit(){var r=SkuHunterEstimate.forecastAtPrice(input(d("0")),d("11.16"));assertEquals(d("-16.10"),r.profit());}
 @Test void scenarioZeroIsExplicitAndActualUnknownStillBlocksStrictCalculation(){assertTrue(SkuHunterEstimate.forecastAtPrice(input(d("0")),d("40.35")).complete());assertFalse(SkuHunterEstimate.calculate(input(null)).complete());assertFalse(SkuHunterEstimate.forecastAtPrice(input(null),d("40.35")).complete());}
 @Test void physicalReadinessIsNotConferredByForecast(){var strict=SkuHunterEstimate.calculate(input(d("0")));assertFalse(strict.complete());assertTrue(strict.missing().contains("Measured packed weight"));assertTrue(strict.missing().contains("Validated cold-chain packout"));}
 @Test void sourcedExtrasAreChargedOnceAndInvalidPriceRejected(){var r=SkuHunterEstimate.forecastAtPrice(input(d("3")),d("40.35"));assertEquals(d("29.37"),r.landed());assertEquals(d("4.93"),r.profit());assertThrows(IllegalArgumentException.class,()->SkuHunterEstimate.forecastAtPrice(input(d("0")),d("0")));}
}
