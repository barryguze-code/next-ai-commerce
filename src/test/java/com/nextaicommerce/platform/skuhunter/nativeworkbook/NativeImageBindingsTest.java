package com.nextaicommerce.platform.skuhunter.nativeworkbook;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;
class NativeImageBindingsTest {
 @Test void nativeNumberedImageSlotsKeepExactOrder(){for(int n=1;n<=8;n++){var b=NativeBindings.forKey("other_product_image_locator_"+n+"[marketplace_id=ATVPDKIKX0DER]#1.media_location");assertEquals("pack.otherImageUrls["+(n-1)+"]",b.sourcePath());assertEquals("CHILD",b.applicability());assertEquals("MAPPED",b.disposition());}}
 @Test void mainAndLegacyRepeatedImagesUnchanged(){assertEquals("pack.mainImageUrl",NativeBindings.forKey("main_product_image_locator[marketplace_id=ATVPDKIKX0DER]#1.media_location").sourcePath());assertEquals("pack.otherImageUrls[0]",NativeBindings.forKey("other_product_image_locator#1.media_location").sourcePath());}
 @Test void differentOfferImagesAndUnsupportedSlotsAreNotBorrowed(){for(String key:new String[]{"other_offer_image_locator_1#1.media_location","other_product_image_locator_0#1.media_location","other_product_image_locator_9#1.media_location","other_product_image_locator_1#2.media_location"})assertEquals("UNSUPPORTED",NativeBindings.forKey(key).disposition());}
}
