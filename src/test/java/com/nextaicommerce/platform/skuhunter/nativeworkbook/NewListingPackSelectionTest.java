package com.nextaicommerce.platform.skuhunter.nativeworkbook;
import java.util.*;import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class NewListingPackSelectionTest {
 @Test void divisibleCasesUseExactQuarters(){assertEquals(List.of(4,8,12,16),NewListingPackSelection.packs(16));assertEquals(List.of(5,10,15,20),NewListingPackSelection.packs(20));assertEquals(List.of(12,24,36,48),NewListingPackSelection.packs(48));}
 @Test void ownerExamples(){assertEquals(List.of(1),NewListingPackSelection.packs(1));assertEquals(List.of(2,4,6,12),NewListingPackSelection.packs(12));assertEquals(List.of(3,6,12,15),NewListingPackSelection.packs(15));assertEquals(List.of(6,12,18,24),NewListingPackSelection.packs(24));}
 @Test void smallCasesCapDeduplicateAndSort(){assertEquals(List.of(2),NewListingPackSelection.packs(2));assertEquals(List.of(2,3),NewListingPackSelection.packs(3));assertEquals(List.of(2,4),NewListingPackSelection.packs(4));assertEquals(List.of(2,4,5),NewListingPackSelection.packs(5));assertEquals(List.of(2,4,6,9),NewListingPackSelection.packs(9));}
 @Test void tiesDownAndNoBackfill(){assertEquals(List.of(3,6,12,18),NewListingPackSelection.packs(18));assertEquals(List.of(3,6,12,13),NewListingPackSelection.packs(13));}
 @Test void invalidOrUnknownCaseRejected(){for(int n:new int[]{Integer.MIN_VALUE,-1,0})assertThrows(IllegalArgumentException.class,()->NewListingPackSelection.packs(n));}
 @Test void boundedForHugeCaseAndInvariants(){for(int n:new int[]{2,7,12,13,15,24,48,100,Integer.MAX_VALUE}){var p=NewListingPackSelection.packs(n);assertTrue(p.size()<=4);assertEquals(n,p.getLast());assertTrue(p.stream().allMatch(x->x>=2&&x<=n));assertEquals(p,new ArrayList<>(new TreeSet<>(p)));}}
}
