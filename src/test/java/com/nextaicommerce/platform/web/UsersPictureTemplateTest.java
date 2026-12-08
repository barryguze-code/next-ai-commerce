package com.nextaicommerce.platform.web;
import java.nio.file.*;import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.*;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import static org.junit.jupiter.api.Assertions.*;
class UsersPictureTemplateTest {
 @Test void filteredAccountUserRetainsAuthorizedReadPhotoWithoutEnablingWorkspacePhotoWrites()throws Exception{
  UUID account=UUID.randomUUID(),workspace=UUID.randomUUID(),user=UUID.randomUUID();
  String source=Files.readString(Path.of("src/main/resources/templates/users.html"));int start=source.indexOf("<tr class=\"access-row\"");String row=source.substring(start,source.indexOf("</tr>",start)+5);
  var engine=new SpringTemplateEngine();engine.setTemplateResolver(new StringTemplateResolver());var servlet=new MockServletContext();var context=new WebContext(JakartaServletWebApplication.buildApplication(servlet).buildExchange(new MockHttpServletRequest(servlet),new MockHttpServletResponse()));
  context.setVariable("selectedAccountId",account);context.setVariable("workspaceScope",workspace);context.setVariable("members",List.of(new WorkspaceAccessRepository.MemberView(user,"Teammate","member@example.test","OPERATOR","ACTIVE",0)));context.setVariable("manageFilteredAccount",false);context.setVariable("isSuperAdmin",false);context.setVariable("signedInEmail","viewer@example.test");context.setVariable("stores",List.of());
  String html=engine.process("<table><tbody>"+row+"</tbody></table>",context);
  assertTrue(html.contains("data-picture-read-url=\"/app/collaboration/personal/accounts/"+account+"/members/"+user+"/picture\""),html);
  assertFalse(html.contains("data-picture-id="),"A read fix must not enable the session-account edit route");
 }
}
