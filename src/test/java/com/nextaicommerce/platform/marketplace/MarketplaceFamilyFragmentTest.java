package com.nextaicommerce.platform.marketplace;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.FileTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import org.springframework.mock.web.*;
class MarketplaceFamilyFragmentTest {
 @Test void deferredContentUsesExistingRowActionsAndQuantityMarkup(){
  var resolver=new FileTemplateResolver();resolver.setPrefix("src/main/resources/templates/");resolver.setSuffix(".html");resolver.setTemplateMode("HTML");
  var engine=new SpringTemplateEngine();engine.setTemplateResolver(resolver);
  var servlet=new MockServletContext();var context=new WebContext(JakartaServletWebApplication.buildApplication(servlet).buildExchange(new MockHttpServletRequest(servlet),new MockHttpServletResponse()));
  context.setVariables(Map.of("familyChildren",List.of(MarketplaceSkuCsvExportTest.sku(Map.of("sellerSku","000Child","merchantQuantity",3))),"familyKey","family-unique","selectedAccountId",UUID.randomUUID(),"inventoryStore",UUID.randomUUID(),"canEditCatalog",false));
  String html=engine.process("marketplace-skus",Set.of("familyContent"),context);
  assertThat(html).contains("sku-family-body","000Child","sku-open-actions","family-unique-0","data-label=\"Available\"");
  assertThat(html).doesNotContain("<html","sku-family-heading","data-family-url");
 }
}
