package com.nextaicommerce.platform.collaboration;

import java.util.*;
import java.sql.ResultSet;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CollaborationIndicatorsTest {
    @Test void onlyAuthorizedVisibleMessageEvidenceIsProjected() throws Exception {
        UUID tenant=UUID.randomUUID(),review=UUID.randomUUID();var statements=new ArrayList<String>();
        var rs=mock(ResultSet.class);when(rs.next()).thenReturn(true,false);when(rs.getObject(1,UUID.class)).thenReturn(review);when(rs.getBoolean(2)).thenReturn(true);
        var tokens=mock(java.sql.Array.class);when(tokens.getArray()).thenReturn(new String[]{"https://user:secret@example.com", "https://example.com/help)."});when(rs.getArray(3)).thenReturn(tokens);
        JdbcTemplate jdbc=mock(JdbcTemplate.class,inv->{
            if(inv.getMethod().getName().equals("query")){
                String sql=inv.getArgument(0);statements.add(sql);
                @SuppressWarnings("unchecked") var extractor=(ResultSetExtractor<Object>)inv.getArgument(1);
                assertEquals(tenant,inv.getArgument(3));assertEquals(review,inv.getArgument(4));
                return extractor.extractData(rs);
            }return RETURNS_DEFAULTS.answer(inv);
        });
        var result=new CollaborationRepository(jdbc).indicatorsByReview(tenant,List.of(review),"viewer@example.com");
        assertEquals(new CollaborationRepository.Indicators(true,true),result.get(review));verify(tokens).free();
        String sql=statements.getFirst();assertTrue(sql.contains("attachment.tenant_id=message.tenant_id"));assertTrue(sql.contains("attachment.review_id=message.review_id"));
        assertTrue(sql.contains("message.message_type='TEAM_CHAT'"));assertTrue(sql.contains("message.message_type='PRIVATE_NOTE' AND lower(message.author_email)"));
        assertTrue(sql.contains("review.id IN (?)"));assertTrue(sql.contains(CollaborationRepository.VISIBLE_THREAD));
        assertFalse(sql.contains("attachment.content"));assertFalse(sql.contains("SELECT message.body"));
    }
    @Test void nativeTaskIndicatorsRecheckParentMembershipAndTaskParticipation() throws Exception {
        UUID parent=UUID.randomUUID(),task=UUID.randomUUID(),user=UUID.randomUUID();
        var rs=mock(ResultSet.class);when(rs.next()).thenReturn(true,false);when(rs.getObject(1,UUID.class)).thenReturn(task);when(rs.getBoolean(2)).thenReturn(false);
        var tokens=mock(java.sql.Array.class);when(tokens.getArray()).thenReturn(new String[]{"https://example.com"});when(rs.getArray(3)).thenReturn(tokens);
        var sqls=new ArrayList<String>();
        JdbcTemplate jdbc=mock(JdbcTemplate.class,inv->{
            if(inv.getMethod().getName().equals("queryForObject")&&((String)inv.getArgument(0)).startsWith("select id from app_users"))return user;
            if(inv.getMethod().getName().equals("query")){
                String sql=inv.getArgument(0);sqls.add(sql);assertEquals(parent,inv.getArgument(3));assertEquals(user,inv.getArgument(4));assertEquals(task,inv.getArgument(5));
                @SuppressWarnings("unchecked") var extractor=(ResultSetExtractor<Object>)inv.getArgument(1);return extractor.extractData(rs);
            }return RETURNS_DEFAULTS.answer(inv);
        });
        var parents=mock(ParentTenantRepository.class);when(parents.available("viewer@example.com")).thenReturn(List.of(new ParentTenantRepository.Parent(parent,"Parent")));
        var queue=new PersonalCollaborationQueue(jdbc,parents,mock(com.nextaicommerce.platform.web.WorkspaceAccessRepository.class));
        var card=new PersonalCollaborationQueue.Card(new PersonalCollaborationQueue.Key("TASK",task),"Task",null,"Parent",parent,"ACTIVE",null,"PLATFORM",null,null,new java.sql.Timestamp(0));
        var page=new PersonalCollaborationQueue.Page(List.of(new PersonalCollaborationQueue.Row(card,null)),0);
        assertEquals(new CollaborationRepository.Indicators(false,true),queue.taskIndicatorsByCard(page,"viewer@example.com").get("TASK"+task));
        assertTrue(sqls.getFirst().contains("participant.user_id=?"));assertTrue(sqls.getFirst().contains("file.parent_id=task.parent_id AND file.task_id=task.id"));
        when(parents.available("viewer@example.com")).thenReturn(List.of());sqls.clear();assertTrue(queue.taskIndicatorsByCard(page,"viewer@example.com").isEmpty());assertTrue(sqls.isEmpty());
    }
    @Test void linkValidationRejectsCredentialsAndNonWebUrlsButRetainsBalancedPaths(){
        assertTrue(CollaborationRepository.visibleWebLink("https://example.com/help)."));
        assertTrue(CollaborationRepository.visibleWebLink("https://example.com/wiki/Name_(item)"));
        assertFalse(CollaborationRepository.visibleWebLink("https://user:password@example.com"));
        assertFalse(CollaborationRepository.visibleWebLink("http://example.com:99999"));
        assertTrue(CollaborationRepository.visibleWebLink("https://example.com:65535/path"));
        assertFalse(CollaborationRepository.visibleWebLink("https://"));assertFalse(CollaborationRepository.visibleWebLink("javascript:alert(1)"));
    }
    @Test void emptyBatchDoesNotReadAndOversizedBatchCannotRun(){
        var jdbc=mock(JdbcTemplate.class);var repo=new CollaborationRepository(jdbc);
        assertTrue(repo.indicatorsByReview(UUID.randomUUID(),List.of(),"viewer@example.com").isEmpty());
        assertThrows(IllegalArgumentException.class,()->repo.indicatorsByReview(UUID.randomUUID(),Collections.nCopies(201,UUID.randomUUID()),"viewer@example.com"));
        verifyNoInteractions(jdbc);
    }
}
