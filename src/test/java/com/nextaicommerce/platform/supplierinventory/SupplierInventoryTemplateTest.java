package com.nextaicommerce.platform.supplierinventory;

import static org.assertj.core.api.Assertions.*;
import java.nio.file.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;

class SupplierInventoryTemplateTest {
 @Test void realFragmentRendersScopedDirectUploadWithoutPhysicalLedgerControls()throws Exception{
  var engine=new SpringTemplateEngine();engine.setTemplateResolver(new StringTemplateResolver());var servlet=new MockServletContext();var context=new WebContext(JakartaServletWebApplication.buildApplication(servlet).buildExchange(new MockHttpServletRequest(servlet),new MockHttpServletResponse()));UUID account=UUID.randomUUID(),store=UUID.randomUUID();context.setVariable("selectedAccountId",account);context.setVariable("selectedStoreId",store);context.setVariable("canEditCatalog",true);context.setVariable("buildVersion","supplier-test");context.setVariable("_csrf",new org.springframework.security.web.csrf.DefaultCsrfToken("X-CSRF-TOKEN","_csrf","fixture-token"));
  var html=engine.process(Files.readString(Path.of("src/main/resources/templates/fragments/supplier-inventory.html")),context);assertThat(html).contains("data-origin-account=\""+account+"\"","data-origin-store=\""+store+"\"","value=\"fixture-token\"","name=\"fixedQuantity\" aria-describedby=\"supplier-threshold-help\" type=\"number\"");assertThat(html).contains("data-supplier-upload","Upload inventory").doesNotContain("data-supplier-accept","data-supplier-preview-section","Preview file","Verified FBM SKUs","data-supplier-members");assertThat(html).contains("id=\"supplier-history-dialog\"");assertThat(html).doesNotContain("Move inventory","data-inventory-history-url","Reserved stock");
 }
}
