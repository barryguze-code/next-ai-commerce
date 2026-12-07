package com.nextaicommerce.platform.collaboration;

import java.util.*;import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import com.nextaicommerce.platform.web.WorkspaceAccessRepository;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CollaborationWatchersTest {
 final UUID tenant=UUID.randomUUID(),id=UUID.randomUUID(),actor=UUID.randomUUID(),member=UUID.randomUUID();final String email="owner@example.com";
 record Fixture(CollaborationWatchers service,JdbcTemplate jdbc,CollaborationRepository reviews,WorkspaceAccessRepository access,List<String> sql){}
 private Fixture fixture(boolean operate,boolean team){
  var sql=new ArrayList<String>();var jdbc=mock(JdbcTemplate.class,inv->{if(inv.getArguments().length>0&&inv.getArgument(0) instanceof String q){sql.add(q);return switch(inv.getMethod().getName()){case "query"->q.contains("FOR UPDATE")?List.of(id):List.of();case "queryForObject"->inv.getArgument(1)==UUID.class?actor:inv.getArgument(1)==Boolean.class?false:"";case "update"->1;default->RETURNS_DEFAULTS.answer(inv);};}return RETURNS_DEFAULTS.answer(inv);});
  var reviews=mock(CollaborationRepository.class);when(reviews.review(tenant,id,email)).thenReturn(new CollaborationRepository.Review(id,"CATALOG","item","Item",null,"CONVERSATION","Task","ACTIVE",email,null,null,null,Instant.now(),Instant.now(),null,team?1:2,team?0:2,"Owner","{}","/app/catalog",false));
  var access=mock(WorkspaceAccessRepository.class);when(access.canOperateAccount(tenant,email)).thenReturn(operate);
  return new Fixture(spy(new CollaborationWatchers(jdbc,reviews,access)),jdbc,reviews,access,sql);
 }
 private CollaborationWatchers.Selection selection(Set<UUID> selected,long revision,boolean managed){return new CollaborationWatchers.Selection(List.of(new CollaborationWatchers.Choice(member,"Teammate","member@example.com",null)),selected,revision,managed);}
 @Test void readOnlyRoleAndPrivateOnlyConversationsCannotEditLoop(){
  var f=fixture(false,true);assertThatThrownBy(()->f.service.replace(tenant,id,email,Set.of(member),0)).isInstanceOf(AccessDeniedException.class);assertThat(f.sql).noneMatch(s->s.startsWith("INSERT")||s.startsWith("DELETE")||s.startsWith("UPDATE"));
  var privateThread=fixture(true,false);assertThatThrownBy(()->privateThread.service.replace(tenant,id,email,Set.of(member),0)).isInstanceOf(IllegalArgumentException.class);assertThat(privateThread.sql).noneMatch(s->s.contains("FOR UPDATE"));
 }
 @Test void foreignOrRevokedMemberAndStaleRevisionAreRejectedBeforeWrites(){
  var f=fixture(true,true);doReturn(selection(Set.of(member),2,true)).when(f.service).selection(tenant,id,email);
  assertThatThrownBy(()->f.service.replace(tenant,id,email,Set.of(member),1)).hasMessageContaining("another window");
  assertThatThrownBy(()->f.service.replace(tenant,id,email,Set.of(UUID.randomUUID()),2)).hasMessageContaining("active teammates");
  assertThat(f.sql).anyMatch(s->s.contains("FOR UPDATE")).noneMatch(s->s.startsWith("INSERT")||s.startsWith("UPDATE")||s.startsWith("DELETE"));
 }
 @Test void explicitEmptyIsPersistedWithRevisionAndDoesNotWriteMessagesOrEmailQueues(){
  var f=fixture(true,true);doReturn(selection(Set.of(member),0,false),selection(Set.of(),1,true)).when(f.service).selection(tenant,id,email);
  var result=f.service.replace(tenant,id,email,Set.of(),0);
  assertThat(result.managed()).isTrue();assertThat(result.selected()).isEmpty();
  assertThat(f.sql).anyMatch(s->s.startsWith("INSERT INTO collaboration_review_loop_settings"))
   .anyMatch(s->s.startsWith("DELETE FROM collaboration_review_watchers"))
   .anyMatch(s->s.contains("COLLABORATION_LOOP_UPDATED"))
   .anyMatch(s->s.contains("has_other_contributor=has_other_contributor OR created_by IS DISTINCT FROM"))
   .noneMatch(s->s.contains("INSERT INTO collaboration_messages")||s.contains("collaboration_mentions")||s.contains("collaboration_task_participants"));
 }
 @Test void unchangedManagedSelectionDoesNotBumpRevisionOrAudit(){
  var f=fixture(true,true);var state=selection(Set.of(member),3,true);doReturn(state).when(f.service).selection(tenant,id,email);
  assertThat(f.service.replace(tenant,id,email,Set.of(member),3)).isEqualTo(state);
  assertThat(f.sql).noneMatch(s->s.startsWith("INSERT")||s.startsWith("UPDATE")||s.startsWith("DELETE"));
 }
 @Test void inactivePhotoActorOrMemberCannotLoadStoredBytes(){
  var f=fixture(true,true);when(f.access.canAccessAccount(tenant,email,false)).thenReturn(true);
  assertThatThrownBy(()->f.service.photo(tenant,member,email,false)).isInstanceOf(AccessDeniedException.class);
  assertThat(f.sql).anyMatch(s->s.contains("actor.status='ACTIVE'")).noneMatch(s->s.startsWith("SELECT content_type,image_bytes"));
 }
 @Test void crossAccountPhotoIsDeniedBeforeLoadingBytes(){
  var f=fixture(true,true);assertThatThrownBy(()->f.service.photo(tenant,member,email,false)).isInstanceOf(AccessDeniedException.class);assertThat(f.sql).noneMatch(s->s.contains("user_profile_pictures"));
 }
}
