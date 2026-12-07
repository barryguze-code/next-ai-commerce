package com.nextaicommerce.platform.collaboration;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CollaborationCreationRetryTest {
    @Test void retryUsesExactCommittedIdsAndLocksBeforeLookup() {
        UUID tenant=UUID.randomUUID(),request=UUID.randomUUID(),review=UUID.randomUUID(),message=UUID.randomUUID();
        var events=new ArrayList<String>();var saved=new ArrayList<String[]>();
        JdbcTemplate jdbc=mock(JdbcTemplate.class,inv->{
            if(inv.getMethod().getName().equals("query")){
                String sql=inv.getArgument(0);if(sql.contains("pg_advisory")){events.add("lock");return null;}
                if(sql.contains("_createRequestHash")){events.add("lookup");return List.copyOf(saved);}
            }return RETURNS_DEFAULTS.answer(inv);
        });
        var repo=spy(new CollaborationRepository(jdbc));
        var posted=new CollaborationRepository.PostedMessage(review,message);
        doReturn(posted).when(repo).createInitialConversation(eq(tenant),eq("FBA_SHIPMENT"),eq("store|shipment"),eq("Shipment"),isNull(),eq("CONVERSATION"),eq("Check shipment"),eq("Check boxes"),eq("TEAM_CHAT"),anyString(),isNull(),eq("creator@example.com"),eq(Set.of()),isNull(),eq("America/Los_Angeles"),eq(List.of()));
        doReturn(new CollaborationRepository.Review(UUID.randomUUID(),"CATALOG","product","Product",null,"CONVERSATION","Task","ACTIVE","owner@example.com",null,null,null,java.time.Instant.now(),java.time.Instant.now(),null,1,0,"Owner","{}","/app/catalog",false)).when(repo).review(tenant,review,"creator@example.com");
        var first=submit(repo,request,tenant,"Check boxes");assertEquals(posted,first);
        var snapshot=ArgumentCaptor.forClass(String.class);
        verify(repo).createInitialConversation(eq(tenant),eq("FBA_SHIPMENT"),eq("store|shipment"),eq("Shipment"),isNull(),eq("CONVERSATION"),eq("Check shipment"),eq("Check boxes"),eq("TEAM_CHAT"),snapshot.capture(),isNull(),eq("creator@example.com"),eq(Set.of()),isNull(),eq("America/Los_Angeles"),eq(List.of()));
        var node=new ObjectMapper().readTree(snapshot.getValue());
        saved.add(new String[]{review.toString(),node.get("_createRequestHash").asText(),message.toString()});
        assertEquals(posted,submit(repo,request,tenant,"Check boxes"));
        assertThrows(IllegalArgumentException.class,()->submit(repo,request,tenant,"Different boxes"));
        assertEquals(List.of("lock","lookup","lock","lookup","lock","lookup"),events);
        verify(repo,times(1)).createInitialConversation(any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any(),any());
    }
    private CollaborationRepository.PostedMessage submit(CollaborationRepository repo,UUID request,UUID tenant,String body){
        return repo.createInitialConversationOnce(request,tenant,"FBA_SHIPMENT","store|shipment","Shipment",null,"CONVERSATION","Check shipment",body,"TEAM_CHAT","{}",null,"creator@example.com",Set.of(),null,"America/Los_Angeles",List.of());
    }
}
