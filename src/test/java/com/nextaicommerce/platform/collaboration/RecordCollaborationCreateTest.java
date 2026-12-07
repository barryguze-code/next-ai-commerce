package com.nextaicommerce.platform.collaboration;

import com.nextaicommerce.platform.web.AccountSelectionController;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.ObjectMapper;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RecordCollaborationCreateTest {
    private final UUID tenant=UUID.randomUUID(),item=UUID.randomUUID(),review=UUID.randomUUID();
    private final CollaborationRepository.PostedMessage posted=new CollaborationRepository.PostedMessage(review,UUID.randomUUID());
    private final CollaborationRepository repository=mock(CollaborationRepository.class,invocation->
        invocation.getMethod().getName().equals("createInitialConversation")?posted:RETURNS_DEFAULTS.answer(invocation));
    private final CollaborationMentionService mentions=mock(CollaborationMentionService.class);
    private final UsernamePasswordAuthenticationToken user=new UsernamePasswordAuthenticationToken("creator@example.com","unused");
    private final MockMvc mvc=MockMvcBuilders.standaloneSetup(new CollaborationController(repository,mentions,new ObjectMapper())).build();
    private MockHttpServletRequestBuilder request(String accept){
        var session=new MockHttpSession();session.setAttribute(AccountSelectionController.TENANT_ID,tenant);
        return post("/app/collaboration/reviews").accept(accept).session(session).principal(user)
            .param("subjectType","CATALOG").param("subjectKey",item.toString()).param("subjectLabel","Product")
            .param("title","Follow up").param("message","Check stock").param("contextSnapshot","{}")
            .param("parentUrl","/app/inventory/replenishment").param("returnTo","/app/inventory/replenishment");
    }
    @Test void initialRecordMessageReturnsJsonWithoutRedirectAndRetainsSessionScope() throws Exception {
        mvc.perform(request("application/json"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.reviewId").value(review.toString()))
            .andExpect(header().doesNotExist("Location")).andExpect(header().string("Cache-Control","no-store"));
        verify(repository).createInitialConversation(tenant,"CATALOG",item.toString(),"Product",null,"CONVERSATION",
            "Follow up","Check stock","TEAM_CHAT","{}","/app/inventory/replenishment",user.getName(),Set.of(),null,"America/Los_Angeles",List.of());
        verify(mentions).queue(tenant,posted,"Check stock",user.getName());
    }
    @Test void nativeHtmlSubmitRetainsExistingRedirect() throws Exception {
        mvc.perform(request("text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")).andExpect(status().is3xxRedirection())
            .andExpect(redirectedUrl("/app/inventory/replenishment"));
        verify(mentions).queue(tenant,posted,"Check stock",user.getName());
    }
    @Test void privateNoteDoesNotQueueTeamNotifications() throws Exception {
        mvc.perform(request("application/json").param("messageType","PRIVATE_NOTE"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.reviewId").value(review.toString()));
        verifyNoInteractions(mentions);
    }
    @Test void invalidMessageDoesNotWriteOrNotify() throws Exception {
        mvc.perform(request("application/json").with(request->{request.setParameter("message","");return request;}))
            .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").exists());
        verifyNoInteractions(repository,mentions);
    }
}
