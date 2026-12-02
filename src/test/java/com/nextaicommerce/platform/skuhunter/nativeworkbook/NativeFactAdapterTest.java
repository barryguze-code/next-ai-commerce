package com.nextaicommerce.platform.skuhunter.nativeworkbook;
import org.junit.jupiter.api.Test;import static org.junit.jupiter.api.Assertions.*;import tools.jackson.databind.json.JsonMapper;import java.util.*;
class NativeFactAdapterTest {
 static String family(String details){return "{\"productType\":\"DAIRY_BASED_CHEESE\",\"parents\":[],\"children\":[{\"sku\":\"CHEESE-2\",\"item\":\"item\",\"upc\":\"000012345678\",\"actualBrand\":\"Brand\",\"manufacturer\":\"Maker\",\"proposedPack\":2,\"proposedSize\":\"6 Ounce (Pack of 2)\",\"storage\":\"Refrigerated\",\"productDetails\":"+details+"}]}";}
 @Test void productDetailsRetainSourcesAndExactPackSize()throws Exception{
  var node=new JsonMapper().readTree(family("{\"description\":{\"value\":\"Sourced description\",\"source\":\"Manufacturer\",\"basis\":\"RETAIL_UNIT\"},\"bullets\":[{\"value\":\"Milk cheese\",\"source\":\"Manufacturer\",\"basis\":\"RETAIL_UNIT\"}],\"color\":{\"value\":\"Ivory\",\"source\":\"Supplier\",\"basis\":\"RETAIL_UNIT\"},\"heatSensitive\":{\"value\":\"true\",\"source\":\"Supplier\",\"basis\":\"DECLARED\"},\"temperatureRating\":{\"value\":\"Chilled: 33 to 38 degrees\",\"source\":\"Supplier\",\"basis\":\"SUPPLIER_TEMPERATURE_CATEGORY\"}}"));
  var facts=new NativeFactAdapter().rows(node,"handoff",Map.of()).getFirst().facts();
  assertEquals("Sourced description",facts.get("retail.description").value());assertEquals("Manufacturer",facts.get("retail.description").source());assertEquals("Milk cheese",facts.get("retail.bullets[0]").value());assertEquals("Ivory",facts.get("retail.color").value());assertEquals("true",facts.get("retail.heatSensitive").value());assertEquals("Chilled: 33 to 38 degrees",facts.get("retail.storage").value());assertEquals("2",facts.get("pack.units").value());assertEquals("6 Ounce (Pack of 2)",facts.get("pack.sizeLabel").value());
 }
 @Test void missingDetailsStayUnknownAndRefrigerationDoesNotInventNumericTemperature()throws Exception{
  var facts=new NativeFactAdapter().rows(new JsonMapper().readTree(family("{}")),"handoff",Map.of()).getFirst().facts();assertFalse(facts.containsKey("retail.color"));assertFalse(facts.containsKey("retail.heatSensitive"));assertEquals("Refrigerated",facts.get("retail.storage").value());
 }
 @Test void unsourcedDetailFailsBeforeGeneration()throws Exception{assertThrows(IllegalArgumentException.class,()->new NativeFactAdapter().rows(new JsonMapper().readTree(family("{\"description\":{\"value\":\"Unproven\"}}")),"handoff",Map.of()));}
}
