package com.nextaicommerce.platform.orders;
import java.nio.file.*;import java.util.*;import org.junit.jupiter.api.Test;import org.thymeleaf.context.Context;import org.thymeleaf.spring6.SpringTemplateEngine;import org.thymeleaf.templateresolver.StringTemplateResolver;import static org.assertj.core.api.Assertions.assertThat;
class OrderPackingActionEligibilityTest{
 @Test void originalPackingMarkerIsAbsentOnlyForFbaAndRetainedForFbmAndUnknown()throws Exception{
  String source=Files.readString(Path.of("src/main/resources/templates/orders.html"));var match=java.util.regex.Pattern.compile("<span th:if=\"[^\"]*\" hidden th:attr=\"data-packing-slip-order=[^\"]*\"></span>").matcher(source);assertThat(match.find()).isTrue();String fragment=match.group();var engine=new SpringTemplateEngine();engine.setTemplateResolver(new StringTemplateResolver());
  StringBuilder fixture=new StringBuilder();for(String channel:List.of("FBA","FBM","UNKNOWN")){var c=new Context();c.setVariable("itemStat",Map.of("first",true));c.setVariable("order",Map.of("fulfillmentTag",channel,"amazonOrderId","113-8381628-1613011","amazonStatus","Shipped"));c.setVariable("canEditCatalog",true);String html=engine.process(fragment,c);fixture.append("<article class=\"order-row\"><b>").append(channel).append("</b><div class=\"item-actions\">").append(html).append("</div></article>");if(channel.equals("FBA"))assertThat(html).doesNotContain("data-packing-slip-order");else assertThat(html).contains("data-packing-slip-order=\"113-8381628-1613011\"");}
  if(Boolean.getBoolean("packing.action.render"))Files.writeString(Path.of(".local/fba-sync-standard/packing-fragments.html"),fixture.toString());
 }
}
