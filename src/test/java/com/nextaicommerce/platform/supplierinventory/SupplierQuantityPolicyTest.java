package com.nextaicommerce.platform.supplierinventory;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
class SupplierQuantityPolicyTest {
 @Test void thresholdIsInclusiveAndCapIsFixedNotDividedIntoPacks(){
  assertEquals(0,SupplierQuantityPolicy.evaluate(59L,true,60,3).newSnapshotAllowance());
  assertEquals(3,SupplierQuantityPolicy.evaluate(60L,true,60,3).newSnapshotAllowance());
  assertEquals(3,SupplierQuantityPolicy.evaluate(3129L,true,60,3).newSnapshotAllowance());
 }
 @Test void missingOrUnverifiedSourceCannotMeanZeroOrPositive(){
  assertNull(SupplierQuantityPolicy.evaluate(null,true,60,3).newSnapshotAllowance());
  assertNull(SupplierQuantityPolicy.evaluate(78L,false,60,3).newSnapshotAllowance());
 }
 @Test void configuredPositiveQuantitiesAreNotAnExampleOnlyEnum(){
  assertEquals(2,SupplierQuantityPolicy.evaluate(60L,true,60,2).newSnapshotAllowance());
  assertEquals(Integer.MAX_VALUE,SupplierQuantityPolicy.evaluate(60L,true,60,Integer.MAX_VALUE).newSnapshotAllowance());
 }
 @Test void nonpositiveAndTransportOverflowTargetsAreRejected(){
  for(long cap:new long[]{0,-1,(long)Integer.MAX_VALUE+1})
   assertThrows(IllegalArgumentException.class,()->SupplierQuantityPolicy.evaluate(60L,true,60,cap));
 }
}
