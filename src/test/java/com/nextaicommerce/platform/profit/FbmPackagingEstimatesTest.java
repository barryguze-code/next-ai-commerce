package com.nextaicommerce.platform.profit;

import com.nextaicommerce.platform.orders.PackingPackageNames;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FbmPackagingEstimatesTest {
 private static BigDecimal n(String v){return v==null?null:new BigDecimal(v);}
 private static PackingPackageNames.Choice choice(String name,String rate,String currency,String edge){return new PackingPackageNames.Choice(name,n(rate),"KNOWN",currency,LocalDate.of(2026,12,7),"",LocalDate.of(2026,12,1),"PACKAGE",List.of(),edge==null?null:new PackingPackageNames.Dimensions(n(edge),n(edge),n(edge),"in",1));}
 private static FbmPackagingEstimates.Product product(String eaches,String caseUnits,String edge){return new FbmPackagingEstimates.Product(n(eaches),n(caseUnits),n(edge),n(edge),n(edge),"in",n("12"),"lb","UNKNOWN");}
 @Test void caseVolumeIsDividedByCaseUnitsAndSmallestVolumeWinsNotCheapestRate(){
  var e=FbmPackagingEstimates.estimate(List.of(product("6","12","10")),List.of(choice("Small","10","USD","9"),choice("Large","5","USD","12")),Map.of());
  assertThat(e.packages()).hasSize(1);assertThat(e.packages().getFirst().description()).isEqualTo("Small");
  assertThat(e.source()).startsWith("Estimated").contains("units per case","25%","6.00 lb","Save & Close");
 }
 @Test void missingMeasurementsUseHighestRatedAccountAllowanceNotFirstOrCheapest(){
  var e=FbmPackagingEstimates.estimate(List.of(product("6","12",null)),List.of(choice("Cheap","2","USD","5"),choice("Allowance","12","USD",null)),Map.of());
  assertThat(e.packages().getFirst().description()).isEqualTo("Allowance");assertThat(e.source()).contains("incomplete","not a carrier quote or cost ceiling");
 }
 @Test void knownOversizeVolumeUsesMultipleParcelsAndDoesNotTruncateSafetyLimit(){
  var choices=List.of(choice("Box","9","USD","10"));
  var e=FbmPackagingEstimates.estimate(List.of(product("24","12","10")),choices,Map.of());
  assertThat(e.packages()).hasSize(3);assertThat(e.source()).contains("3 parcels");
  assertThat(FbmPackagingEstimates.estimate(List.of(product("1000","1","10")),choices,Map.of())).isNull();
 }
 @Test void coldProductVolumeBranchUsesMatchingProfileOtherwiseTransparentAllowance(){
  var p=new FbmPackagingEstimates.Product(n("1"),n("1"),n("2"),n("2"),n("2"),"in",n("1"),"lb","FROZEN");
  var choices=List.of(choice("Ambient","4","USD","4"),choice("Cold","10","USD","6"));
  assertThat(FbmPackagingEstimates.estimate(List.of(p),choices,Map.of("Ambient","AMBIENT","Cold","FROZEN")).packages().getFirst().description()).isEqualTo("Cold");
  assertThat(FbmPackagingEstimates.estimate(List.of(p),choices,Map.of()).source()).contains("storage heuristic","storage/coolant");
 }
 @Test void mixedStorageIsNotSilentlyDeclaredCompatibleWithOneColdProfile(){
  var a=new FbmPackagingEstimates.Product(n("1"),n("1"),n("2"),n("2"),n("2"),"in",n("1"),"lb","FROZEN");
  var b=new FbmPackagingEstimates.Product(n("1"),n("1"),n("2"),n("2"),n("2"),"in",n("1"),"lb","REFRIGERATED");
  var e=FbmPackagingEstimates.estimate(List.of(a,b),List.of(choice("Cold","10","USD","6")),Map.of("Cold","FROZEN"));
  assertThat(e.source()).contains("highest rated","MIXED");
 }
 @Test void noInventedRatesOrAmbiguousNames(){
  assertThat(FbmPackagingEstimates.estimate(List.of(),List.of(choice("CAD","10","CAD",null),choice("Unrated",null,"USD",null)),Map.of())).isNull();
  assertThat(FbmPackagingEstimates.estimate(List.of(),List.of(choice("Box","10","USD",null),choice("Box","11","USD",null)),Map.of())).isNull();
 }
 @Test void unitsConvertExplicitlyAndUnknownBasisUsesFallback(){
  assertThat(FbmPackagingEstimates.inches(n("2.54"),"cm")).isEqualByComparingTo("1");assertThat(FbmPackagingEstimates.inches(n("2.54"),"centimeters")).isEqualByComparingTo("1");assertThat(FbmPackagingEstimates.pounds(n("16"),"oz")).isEqualByComparingTo("1");
  assertThat(FbmPackagingEstimates.inches(n("2"),"unknown")).isNull();
  var e=FbmPackagingEstimates.estimate(List.of(product("1",null,"2")),List.of(choice("Box","10","USD","5")),Map.of());assertThat(e.source()).contains("incomplete");
 }
 @Test void packagingNeverFillsMissingProductCosts(){
  var e=FbmPackagingEstimates.estimate(List.of(product("1","1","2")),List.of(choice("Box","9","USD","5")),Map.of());
  var total=ProfitEstimate.calculate(List.of(new ProfitEstimate.Line(n("30"),1,null,BigDecimal.ONE,BigDecimal.ZERO)),e.packages().stream().map(ProfitRepository.PackageCost::amount).toList());
  assertThat(total.shippingCost()).isEqualByComparingTo("9");assertThat(total.profit()).isNull();assertThat(total.productCost()).isNull();
 }
}
