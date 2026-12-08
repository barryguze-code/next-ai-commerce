package com.nextaicommerce.platform.collaboration;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;
import org.thymeleaf.context.WebContext;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templateresolver.StringTemplateResolver;
import org.thymeleaf.web.servlet.JakartaServletWebApplication;
import com.nextaicommerce.platform.web.WorkspaceAccessRepository;
import static org.junit.jupiter.api.Assertions.*;

class CollaborationPickerTemplateTest {
    private String render(Object pageMembers) throws Exception {
        var engine = new SpringTemplateEngine();
        engine.setTemplateResolver(new StringTemplateResolver());
        var servlet = new MockServletContext();
        var context = new WebContext(JakartaServletWebApplication.buildApplication(servlet)
            .buildExchange(new MockHttpServletRequest(servlet), new MockHttpServletResponse()));
        context.setVariable("signedInEmail", "viewer@example.com");
        context.setVariable("members", pageMembers);
        return engine.process(Files.readString(Path.of("src/main/resources/templates/fragments/collaboration-assignment.html")), context);
    }

    @Test void usersPageMembersDoNotBreakTheSharedPickerOrAppearInItsUnopenedList() throws Exception {
        var member = new WorkspaceAccessRepository.MemberView(UUID.randomUUID(), "Unrelated Users Member", "member@example.com", "ADMIN", "ACTIVE", 1);
        String html = assertDoesNotThrow(() -> render(List.of(member)));
        assertTrue(html.contains("class=\"assignment-people\"></div>"));
        assertFalse(html.contains("Unrelated Users Member"));
        assertFalse(html.contains("member@example.com"));
    }

    @Test void sharedPickerDoesNotPreloadAnotherPagesSameNamedMembersModel() throws Exception {
        String html = render(List.of(new CollaborationRepository.Member(UUID.randomUUID(), "Other page teammate", "other@example.com", "other")));
        assertFalse(html.contains("Other page teammate"));
        assertFalse(html.contains("name=\"people\""));
    }

    @Test void pagesWithoutAMembersModelKeepThePickerAvailableForScopedClientLoading() throws Exception {
        String html = render(null);
        assertTrue(html.contains("id=\"collaboration-assignment-choices\""));
        assertTrue(html.contains("data-assignment-error"));
    }
}
