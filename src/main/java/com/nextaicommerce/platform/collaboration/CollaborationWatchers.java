package com.nextaicommerce.platform.collaboration;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;
import com.nextaicommerce.platform.web.WorkspaceAccessRepository;

/** Account REVIEW in-app followers only. Never changes message history, access grants or email audiences. */
@Service
class CollaborationWatchers {
 private final JdbcTemplate jdbc;private final CollaborationRepository reviews;private final WorkspaceAccessRepository accounts;
 CollaborationWatchers(JdbcTemplate jdbc,CollaborationRepository reviews,WorkspaceAccessRepository accounts){this.jdbc=jdbc;this.reviews=reviews;this.accounts=accounts;}
 record Person(UUID id,String displayName,String photoUrl){}
 record Choice(UUID id,String name,String email,String photoUrl){}
 record Loop(List<Person> people,long revision,boolean managed,boolean editable){}
 record Selection(List<Choice> choices,Set<UUID> selected,long revision,boolean managed){}
 private void context(UUID tenant,String actor){jdbc.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,tenant.toString());jdbc.queryForObject("SELECT set_config('app.user_email',?,true)",String.class,actor);}
 static String photoUrl(UUID account,UUID member){return "/app/collaboration/personal/accounts/"+account+"/members/"+member+"/picture";}
 private CollaborationRepository.Review editable(UUID tenant,UUID id,String actor){
  if(!accounts.canOperateAccount(tenant,actor))throw new AccessDeniedException("Account editing access required.");
  var review=reviews.review(tenant,id,actor);
  if(review==null)throw new AccessDeniedException("Conversation access required.");
  if(review.messageCount()==review.privateNoteCount())throw new IllegalArgumentException("People can be selected only for a team conversation.");
  return review;
 }
 @Transactional(readOnly=true)
 public List<Choice> choices(UUID tenant,List<CollaborationRepository.Member> members){
  if(members.isEmpty())return List.of();var ids=members.stream().map(CollaborationRepository.Member::id).toList();
  var pictures=new HashSet<>(jdbc.query("SELECT user_id FROM user_profile_pictures WHERE user_id IN ("+String.join(",",Collections.nCopies(ids.size(),"?"))+")",(rs,n)->rs.getObject(1,UUID.class),ids.toArray()));
  return members.stream().map(m->new Choice(m.id(),m.name(),m.email(),pictures.contains(m.id())?photoUrl(tenant,m.id()):null)).toList();
 }
 @Transactional(readOnly=true)
 public Selection selection(UUID tenant,UUID id,String actor){
  context(tenant,actor);editable(tenant,id,actor);var choices=choices(tenant,reviews.membersForReview(tenant,id,actor));
  context(tenant,actor);var loop=loops(tenant,List.of(id),actor).get(id);if(loop==null)throw new AccessDeniedException("Conversation access required.");
  var valid=choices.stream().map(Choice::id).collect(java.util.stream.Collectors.toSet());
  var selected=new LinkedHashSet<UUID>();loop.people().forEach(p->{if(valid.contains(p.id()))selected.add(p.id());});
  return new Selection(choices,Set.copyOf(selected),loop.revision(),loop.managed());
 }
 @Transactional
 public Selection replace(UUID tenant,UUID id,String actor,Set<UUID> requested,long revision){
  if(requested==null||requested.size()>500||revision<0)throw new IllegalArgumentException("Choose a valid set of teammates.");
  context(tenant,actor);editable(tenant,id,actor);
  var locked=jdbc.query("SELECT id FROM collaboration_reviews WHERE tenant_id=? AND id=? FOR UPDATE",(rs,n)->rs.getObject(1,UUID.class),tenant,id);
  if(locked.isEmpty())throw new AccessDeniedException("Conversation access required.");
  var current=selection(tenant,id,actor); // Fresh permissions and version after the parent lock.
  if(current.revision()!=revision)throw new IllegalArgumentException("People changed in another window. Reload the chooser before saving.");
  var valid=current.choices().stream().map(Choice::id).collect(java.util.stream.Collectors.toSet());
  if(!valid.containsAll(requested))throw new IllegalArgumentException("Choose active teammates with access to this account and source store.");
  if(current.managed()&&current.selected().equals(requested))return current;
  UUID user=jdbc.queryForObject("SELECT id FROM app_users WHERE lower(email)=lower(?) AND status='ACTIVE'",UUID.class,actor);
  if(current.managed()){
   if(jdbc.update("UPDATE collaboration_review_loop_settings SET revision=revision+1,updated_by=?,updated_at=now() WHERE tenant_id=? AND review_id=? AND revision=?",user,tenant,id,revision)!=1)throw new IllegalArgumentException("People changed in another window.");
  }else jdbc.update("INSERT INTO collaboration_review_loop_settings(tenant_id,review_id,revision,updated_by) VALUES (?,?,1,?)",tenant,id,user);
  jdbc.update("DELETE FROM collaboration_review_watchers WHERE tenant_id=? AND review_id=?",tenant,id);
  for(UUID member:requested)jdbc.update("INSERT INTO collaboration_review_watchers(tenant_id,review_id,user_id) VALUES (?,?,?)",tenant,id,member);
  jdbc.update("UPDATE collaboration_reviews SET has_other_contributor=has_other_contributor OR created_by IS DISTINCT FROM ?,updated_at=now() WHERE tenant_id=? AND id=?",user,tenant,id);
  jdbc.update("INSERT INTO audit_events(tenant_id,actor_user_id,action,target_type,target_id,reason) VALUES (?,?,'COLLABORATION_LOOP_UPDATED','COLLABORATION_REVIEW',?,'Explicit in-app loop updated; email recipients unchanged')",tenant,user,id.toString());
  return selection(tenant,id,actor);
 }
 @Transactional(readOnly=true)
 public Map<UUID,Loop> loops(UUID tenant,List<UUID> ids,String actor){
  if(ids.isEmpty())return Map.of();if(ids.size()>200)throw new IllegalArgumentException("Narrow the conversation page.");context(tenant,actor);
  var visible=reviews.reviewsByIds(tenant,ids,actor);var derived=reviews.peopleByReview(tenant,ids,actor);context(tenant,actor);
  String marks=String.join(",",Collections.nCopies(ids.size(),"?"));var args=new ArrayList<Object>();args.add(tenant);args.addAll(ids);
  var revisions=new HashMap<UUID,Long>();jdbc.query("SELECT review_id,revision FROM collaboration_review_loop_settings WHERE tenant_id=? AND review_id IN ("+marks+")",(org.springframework.jdbc.core.RowCallbackHandler)r->revisions.put(r.getObject(1,UUID.class),r.getLong(2)),args.toArray());
  var explicit=new HashMap<UUID,List<Person>>();
  String sourceAccess=CollaborationRepository.sourceAccessFor("person.email");
  jdbc.query("""
   SELECT w.review_id,person.id,person.display_name,picture.user_id FROM collaboration_review_watchers w
   JOIN collaboration_reviews review ON review.tenant_id=w.tenant_id AND review.id=w.review_id
   JOIN app_users person ON person.id=w.user_id AND person.status='ACTIVE' LEFT JOIN user_profile_pictures picture ON picture.user_id=person.id
   WHERE w.tenant_id=? AND w.review_id IN (%s)
    AND (EXISTS(SELECT 1 FROM effective_account_memberships m WHERE m.tenant_id=w.tenant_id AND m.user_id=person.id)
     OR EXISTS(SELECT 1 FROM platform_administrators p WHERE p.user_id=person.id AND p.active)) AND (%s)
   ORDER BY w.review_id,lower(person.display_name),person.id
   """.formatted(marks,sourceAccess),(org.springframework.jdbc.core.RowCallbackHandler)r->explicit.computeIfAbsent(r.getObject(1,UUID.class),k->new ArrayList<>()).add(new Person(r.getObject(2,UUID.class),r.getString(3),r.getObject(4)==null?null:photoUrl(tenant,r.getObject(2,UUID.class)))),args.toArray());
  boolean canEdit=accounts.canOperateAccount(tenant,actor);var result=new HashMap<UUID,Loop>();
  for(var review:visible){boolean team=review.messageCount()>review.privateNoteCount();var legacy=derived.getOrDefault(review.id(),List.of()).stream().map(p->new Person(p.id(),p.displayName(),p.photoUrl())).toList();
   result.put(review.id(),new Loop(team?(revisions.containsKey(review.id())?List.copyOf(explicit.getOrDefault(review.id(),List.of())):legacy):List.of(),revisions.getOrDefault(review.id(),0L),revisions.containsKey(review.id()),team&&canEdit));
  }return Map.copyOf(result);
 }
 record Picture(String type,byte[] bytes){}
 @Transactional(readOnly=true)
 public Picture photo(UUID tenant,UUID person,String actor,boolean staff){
  if(!accounts.canAccessAccount(tenant,actor,staff))throw new AccessDeniedException("Account access required.");context(tenant,actor);
  if(!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM app_users u WHERE u.id=? AND u.status='ACTIVE' AND EXISTS(SELECT 1 FROM app_users actor WHERE lower(actor.email)=lower(?) AND actor.status='ACTIVE') AND (EXISTS(SELECT 1 FROM effective_account_memberships m WHERE m.tenant_id=? AND m.user_id=u.id) OR EXISTS(SELECT 1 FROM platform_administrators p WHERE p.user_id=u.id AND p.active)))",Boolean.class,person,actor,tenant)))throw new AccessDeniedException("Active account teammate required.");
  var rows=jdbc.query("SELECT content_type,image_bytes FROM user_profile_pictures WHERE user_id=?",(rs,n)->new Picture(rs.getString(1),rs.getBytes(2)),person);return rows.isEmpty()?null:rows.getFirst();
 }
}
