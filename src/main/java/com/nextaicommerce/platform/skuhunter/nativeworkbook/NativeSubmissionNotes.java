package com.nextaicommerce.platform.skuhunter.nativeworkbook;
import java.util.*;
/** Finite legacy prose is retained as provenance, never used as a substitute for independent submission checks. */
final class NativeSubmissionNotes {
 static final String PREFIX="submission.legacyNote.",BASIS="RETAINED_REVIEW_NOTE_NOT_AMAZON_APPROVAL";
 static final Set<String> NOTES=Set.of("Review draft; family eligibility and Generic brand compatibility not verified.","Review draft: Generic branded product compatibility, GTIN exemption approval and native family compatibility unverified.","Physical packout, cold-chain fit and image rights/depiction remain unverified.","Exact single ASIN returned restriction; this does not establish approval for a new multipack","Fresh local trial; no Amazon upload acceptance claimed.","INCOMPLETE owner review Draft: main image/public image match unverified; private owner reference is not assigned as native MainImage.","Physical packout and all remaining required facts need review. This file has not been submitted to Amazon.");
 static NativeInput normalize(NativeInput input){var facts=new LinkedHashMap<>(input.facts());var blockers=new ArrayList<String>();int n=0;for(var note:input.blockers())if(NOTES.contains(note))facts.put(PREFIX+n++,new NativeInput.Fact(note,"Original immutable workbook review note","",BASIS,false));else blockers.add(note);return new NativeInput(input.sku(),input.role(),facts,blockers,input.identifierEvidence());}
 static boolean retained(String path,NativeInput.Fact fact){return path.startsWith(PREFIX)&&NOTES.contains(fact.value())&&BASIS.equals(fact.basis())&&!fact.conflict()&&"Original immutable workbook review note".equals(fact.source());}
}
