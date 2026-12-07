package com.nextaicommerce.platform.collaboration;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CollaborationDeletionTest {
    @Test void contributedConversationIsNeverDeletedOrAuditedAsDeleted(){
        UUID account=UUID.randomUUID(),id=UUID.randomUUID();var sql=new ArrayList<String>();
        var jdbc=database(id,false,sql);var reviews=mock(CollaborationRepository.class);
        when(reviews.review(account,id,"owner@example.com")).thenReturn(new CollaborationRepository.Review(UUID.randomUUID(),"CATALOG","product","Product",null,"CONVERSATION","Task","ACTIVE","owner@example.com",null,null,null,java.time.Instant.now(),java.time.Instant.now(),null,1,0,"Owner","{}","/app/catalog",false));
        var service=new CollaborationDeletion(jdbc,reviews);
        assertThrows(IllegalArgumentException.class,()->service.delete(account,id,"owner@example.com"));
        assertTrue(sql.stream().noneMatch(s->s.startsWith("DELETE")||s.contains("INSERT INTO audit_events")));
        assertTrue(sql.stream().anyMatch(s->s.contains("FOR UPDATE")));
        assertTrue(sql.stream().anyMatch(s->s.contains("NOT r.has_other_contributor")&&s.contains("r.created_by=")&&s.contains("r.tenant_id=?")));
    }
    @Test void eligibleCreatorDeletionLocksThenAuditsThenDeletes(){
        UUID account=UUID.randomUUID(),id=UUID.randomUUID();var sql=new ArrayList<String>();
        var jdbc=database(id,true,sql);var reviews=mock(CollaborationRepository.class);
        when(reviews.review(account,id,"owner@example.com")).thenReturn(new CollaborationRepository.Review(UUID.randomUUID(),"CATALOG","product","Product",null,"CONVERSATION","Task","ACTIVE","owner@example.com",null,null,null,java.time.Instant.now(),java.time.Instant.now(),null,1,0,"Owner","{}","/app/catalog",false));
        new CollaborationDeletion(jdbc,reviews).delete(account,id,"owner@example.com");
        int lock=index(sql,"FOR UPDATE"),audit=index(sql,"INSERT INTO audit_events"),delete=index(sql,"DELETE FROM collaboration_reviews");
        assertTrue(lock<audit&&audit<delete);
    }
    @Test void inaccessibleConversationNeverReachesMutation(){
        var sql=new ArrayList<String>();var jdbc=database(UUID.randomUUID(),true,sql);
        var reviews=mock(CollaborationRepository.class);
        assertThrows(org.springframework.security.access.AccessDeniedException.class,()->new CollaborationDeletion(jdbc,reviews).delete(UUID.randomUUID(),UUID.randomUUID(),"other@example.com"));
        assertTrue(sql.stream().noneMatch(s->s.startsWith("DELETE")));
    }
    private static int index(List<String> sql,String value){for(int i=0;i<sql.size();i++)if(sql.get(i).contains(value))return i;return -1;}
    private static JdbcTemplate database(UUID id,boolean eligible,List<String> sql){return mock(JdbcTemplate.class,inv->{
        if(inv.getArguments().length>0&&inv.getArgument(0) instanceof String statement){sql.add(statement);
            if(inv.getMethod().getName().equals("query"))return statement.contains("FOR UPDATE")||eligible?List.of(id):List.of();
            if(inv.getMethod().getName().equals("update"))return 1;
        }return RETURNS_DEFAULTS.answer(inv);
    });}
}
