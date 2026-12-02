package com.nextaicommerce.platform.skuhunter;
import java.math.*;import java.util.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class SkuHunterNewPackScenarioTest {
 @Test void newPackScenariosKeepCentRoundedTargetAfterReferralFee(){String[][] rows={{"6.10","3","17.52","54.79","10.75"},{"6.10","12","24.15","148.90","29.21"},{"1.10","12","14.17","41.88","8.23"},{"1.10","24","17.52","67.18","13.18"},{"1.10","36","17.52","87.37","17.14"}};for(var r:rows){var i=input(r[0],Integer.parseInt(r[1]),r[2],BigDecimal.ZERO);var s=SkuHunterEstimate.planningScenario(i);assertEquals(0,s.price().compareTo(new BigDecimal(r[3])));assertEquals(0,s.profit().compareTo(new BigDecimal(r[4])));assertTrue(s.profit().compareTo(s.targetProfit())>=0);assertFalse(SkuHunterEstimate.calculate(i).complete(),"Money-only scenario must not certify physical packout");}}
 @Test void unknownActualExtrasAreMissingRatherThanZero(){var s=SkuHunterEstimate.planningScenario(input("6.10",3,"17.52",null));assertNull(s.price());assertTrue(s.missing().contains("Packaging / coolant extras"));}
 private static SkuHunterEstimate.Inputs input(String unit,int pack,String shipping,BigDecimal scenarioExtras){return new SkuHunterEstimate.Inputs(new BigDecimal(unit),pack,new BigDecimal(shipping),scenarioExtras,new BigDecimal(".30"),"PLATFORM_GROCERY",null,false,false,true,false);}
}
