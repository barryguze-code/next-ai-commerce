package com.nextaicommerce.platform.collaboration;

import java.util.*;
import java.sql.Timestamp;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.security.access.AccessDeniedException;
import com.nextaicommerce.platform.web.WorkspaceAccessRepository;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CollaborationPrioritiesTest {
    static final String ACTOR="admin@example.com";
    final UUID actor=UUID.randomUUID(),owner=UUID.randomUUID(),account=UUID.randomUUID(),a=UUID.randomUUID(),b=UUID.randomUUID(),c=UUID.randomUUID();
    final UUID token=UUID.randomUUID(),nextToken=UUID.randomUUID();
    class Fixture {
        List<PersonalCollaborationQueue.Card> cards=new ArrayList<>();
        Map<UUID,CollaborationPriorities.Rank> ranks=new HashMap<>();
        Set<UUID> readable=new HashSet<>(),writable=new HashSet<>();
        List<String> events=new ArrayList<>(),actorContexts=new ArrayList<>();
        boolean initialized=true,mutated=false;int ownerReads=0;UUID currentAccount;
        final PersonalCollaborationQueue queue=mock(PersonalCollaborationQueue.class);
        final CollaborationRepository reviews=mock(CollaborationRepository.class);
        final WorkspaceAccessRepository access=mock(WorkspaceAccessRepository.class);
        final JdbcTemplate db;
        final CollaborationPriorities service;
        Fixture() {
            db=mock(JdbcTemplate.class,inv->{
                String method=inv.getMethod().getName();
                if(method.equals("queryForObject")){
                    String sql=inv.getArgument(0);if(sql.contains("set_config('app.user_email'"))actorContexts.add(inv.getArgument(2));
                    if(sql.contains("set_config('app.tenant_id'"))currentAccount=UUID.fromString(inv.getArgument(2));return null;
                }
                if(method.equals("query")){
                    String sql=inv.getArgument(0);
                    if(sql.startsWith("SELECT id,display_name,email FROM app_users WHERE lower"))return List.of(new CollaborationPriorities.Person(actor,"Admin",ACTOR));
                    if(sql.startsWith("SELECT id,display_name,email FROM app_users WHERE id")){ownerReads++;return List.of(new CollaborationPriorities.Person(owner,"Teammate","other@example.com"));}
                    if(sql.startsWith("SELECT id,collaboration_priority_review_scope")){
                        var rows=new ArrayList<UUID>();for(var card:cards)if(account.equals(currentAccount)&&readable.contains(card.key().id()))rows.add(card.key().id());
                        var rs=mock(java.sql.ResultSet.class);int[] index={-1};when(rs.next()).thenAnswer(x->++index[0]<rows.size());when(rs.getObject(1,UUID.class)).thenAnswer(x->rows.get(index[0]));when(rs.getBoolean(2)).thenReturn(true);when(rs.getBoolean(3)).thenAnswer(x->writable.contains(rows.get(index[0])));
                        @SuppressWarnings("unchecked") var extractor=(ResultSetExtractor<Object>)inv.getArgument(1);return extractor.extractData(rs);
                    }
                    if(sql.startsWith("SELECT revision_token")){events.add(sql.endsWith("FOR UPDATE")?"lock":"header");return initialized?List.of(mutated?nextToken:token):List.of();}
                    if(sql.startsWith("SELECT review_id,position"))return new ArrayList<>(ranks.values());
                }
                if(method.equals("queryForList")){events.add("review-lock");return List.of((UUID)inv.getArgument(3));}
                if(method.equals("update")){
                    String sql=inv.getArgument(0);assertFalse(sql.startsWith("DELETE"));assertFalse(sql.startsWith("INSERT"));
                    if(sql.startsWith("UPDATE collaboration_personal_queue_entries")){events.add("position");UUID id=inv.getArgument(3);ranks.put(id,new CollaborationPriorities.Rank(id,inv.getArgument(1),null));return 1;}
                    if(sql.startsWith("UPDATE collaboration_personal_queues")){events.add("revision");assertEquals(token,inv.getArgument(2));mutated=true;return 1;}
                }
                return RETURNS_DEFAULTS.answer(inv);
            });
            when(queue.view(eq(ACTOR),eq(false),eq("ACTIVE"),eq(""))).thenAnswer(x->new PersonalCollaborationQueue.Page(cards.stream().map(card->new PersonalCollaborationQueue.Row(card,null)).toList(),0));
            when(queue.search(any(),eq(ACTOR),anyString())).thenAnswer(x->x.getArgument(0));
            service=new CollaborationPriorities(db,queue,reviews,access);
        }
        Fixture add(UUID id,long position,boolean write){cards.add(card(id));readable.add(id);if(write)writable.add(id);ranks.put(id,new CollaborationPriorities.Rank(id,position,null));return this;}
        CollaborationPriorities.View move(UUID expected,Collection<UUID> visible){return service.move(ACTOR,false,"ACTIVE",owner,new PersonalCollaborationQueue.Key("REVIEW",a),new PersonalCollaborationQueue.Key("REVIEW",c),0,expected,true,null,null,visible);}
    }
    PersonalCollaborationQueue.Card card(UUID id){return new PersonalCollaborationQueue.Card(new PersonalCollaborationQueue.Key("REVIEW",id),"Shared",account,"Account",null,"ACTIVE",null,"CATALOG",null,null,new Timestamp(0));}

    @Test void onlyVisibleEligibleSlotsArePermutedHiddenAndReadonlyPositionsAreUntouched(){
        var ranks=List.of(new CollaborationPriorities.Rank(a,2,null),new CollaborationPriorities.Rank(c,11,null));
        var changes=CollaborationPriorities.moveSlots(ranks,a,c,true);
        assertEquals(Map.of(a,11L,c,2L),changes);assertFalse(changes.containsKey(b));
        assertEquals(Set.of(2L,11L),new HashSet<>(changes.values()));
    }
    @Test void noOpAndMissingAnchorNeverManufactureAQueueSlot(){
        var ranks=List.of(new CollaborationPriorities.Rank(a,3,null),new CollaborationPriorities.Rank(b,7,null));
        assertTrue(CollaborationPriorities.moveSlots(ranks,a,b,false).isEmpty());
        assertThrows(CollaborationTaskQueueRepository.QueueChanged.class,()->CollaborationPriorities.moveSlots(ranks,a,c,true));
    }
    @Test void staleOpaqueTokenStopsBeforeAnyWriteOrActivityNote(){
        var f=new Fixture().add(a,2,true).add(c,11,true);
        assertThrows(CollaborationTaskQueueRepository.QueueChanged.class,()->f.move(UUID.randomUUID(),List.of(a,c)));
        assertEquals(List.of("lock"),f.events);verifyNoInteractions(f.reviews);
    }
    @Test void delegatedMoveSerializesUsesExistingSlotsAndAddsOneTruthfulTeamActivity(){
        var f=new Fixture().add(a,2,true).add(b,7,true).add(c,11,true);
        var view=f.move(token,List.of(a,c));
        assertEquals(7,f.ranks.get(b).position());assertEquals(11,f.ranks.get(a).position());assertEquals(2,f.ranks.get(c).position());
        assertTrue(f.events.indexOf("lock")<f.events.indexOf("position"));assertTrue(f.events.indexOf("revision")>f.events.lastIndexOf("position"));
        verify(f.reviews).reply(account,a,ACTOR,"Admin changed Teammate's priority for this conversation.","TEAM_CHAT",null,List.of());
        assertEquals(0,view.page().revision());assertEquals(nextToken,view.priority().token());assertTrue(view.priority().delegated());assertTrue(f.actorContexts.stream().allMatch(ACTOR::equals));
    }
    @Test void noAdminWriteCapabilityNoNativeTaskAndNoForgedCohort(){
        var f=new Fixture().add(a,2,false).add(c,11,false);assertThrows(AccessDeniedException.class,()->f.move(token,List.of(a,c)));assertTrue(f.events.isEmpty());
        var admin=new Fixture().add(a,2,true).add(c,11,true);assertThrows(AccessDeniedException.class,()->admin.move(token,List.of(a,b,c)));assertTrue(admin.events.isEmpty());
        assertThrows(AccessDeniedException.class,()->admin.service.move(ACTOR,false,"ACTIVE",owner,new PersonalCollaborationQueue.Key("TASK",a),new PersonalCollaborationQueue.Key("REVIEW",c),0,token,true));
    }
    @Test void unsharedOwnerCannotBeResolvedOrProjected(){
        var f=new Fixture();var empty=f.service.view(ACTOR,false,"ACTIVE","",owner);assertTrue(empty.page().rows().isEmpty());assertEquals("",empty.priority().ownerName());assertNull(empty.priority().token());assertFalse(empty.priority().ready());assertEquals(0,f.ownerReads);assertThrows(AccessDeniedException.class,()->f.move(token,List.of(a,c)));assertEquals(0,f.ownerReads);assertTrue(f.events.isEmpty());
    }
    @Test void missingQueueIsNotInitializedByAnotherPersonAndPartialRanksStayTruthful(){
        var f=new Fixture().add(a,37,true);f.initialized=false;var notReady=f.service.view(ACTOR,false,"ACTIVE","",owner);assertFalse(notReady.priority().ready());assertTrue(notReady.priority().editableKeys().isEmpty());
        f.initialized=true;f.cards.add(card(c));f.readable.add(c);f.writable.add(c);
        var partial=f.service.view(ACTOR,false,"ACTIVE","",owner);assertTrue(partial.priority().ready());assertEquals(List.of("REVIEW"+a),partial.priority().editableKeys());assertEquals(1,partial.page().rows().getFirst().position());assertNull(partial.page().rows().getLast().position());assertTrue(partial.priority().notice().contains("read-only"));
    }
    @Test void accountStoreValidationPrecedesProjectionAndCannotBroadenScope(){
        var f=new Fixture();when(f.access.listAccountOptions(ACTOR,false)).thenReturn(List.of());
        assertThrows(AccessDeniedException.class,()->f.service.view(ACTOR,false,"ACTIVE","",owner,UUID.randomUUID(),null));verifyNoInteractions(f.queue);
        assertThrows(IllegalArgumentException.class,()->f.service.view(ACTOR,false,"ACTIVE","",owner,null,UUID.randomUUID()));
    }
    @Test void privateAndClosedCannotBeDelegated(){
        var f=new Fixture();assertThrows(IllegalArgumentException.class,()->f.service.view(ACTOR,false,"PRIVATE","",owner));assertThrows(IllegalArgumentException.class,()->f.service.move(ACTOR,false,"CLOSED",owner,new PersonalCollaborationQueue.Key("REVIEW",a),new PersonalCollaborationQueue.Key("REVIEW",b),0,token,false));verifyNoInteractions(f.queue);
    }
    @Test void emptyPageKeepsAuthorizedDirectoryScopesButNeverIncludesDeniedAccounts(){
        var queue=mock(PersonalCollaborationQueue.class);var access=mock(WorkspaceAccessRepository.class);var reviews=mock(CollaborationRepository.class);
        var allowed=UUID.randomUUID();var denied=UUID.randomUUID();
        when(queue.view(ACTOR,false,"ASSIGNED","")).thenReturn(new PersonalCollaborationQueue.Page(List.of(),0));
        when(access.listAccountOptions(ACTOR,false)).thenReturn(List.of(new WorkspaceAccessRepository.AccountOption(allowed,"Allowed","A",null,List.of()),new WorkspaceAccessRepository.AccountOption(denied,"Denied","D",null,List.of())));
        when(access.canOperateAccount(allowed,ACTOR)).thenReturn(true);when(access.canOperateAccount(denied,ACTOR)).thenReturn(false);
        var controller=new PersonalCollaborationController(queue,mock(PersonalCollaborationActions.class),reviews,access);
        var auth=new org.springframework.security.authentication.UsernamePasswordAuthenticationToken(ACTOR,"unused",List.of());
        var result=(PersonalCollaborationController.Presentation)controller.data("","ASSIGNED",auth).getBody();
        assertEquals(Set.of(allowed),result.editableAccounts());assertTrue(result.rows().isEmpty());
    }

}
