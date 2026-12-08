package com.nextaicommerce.platform.collaboration;

import java.sql.Timestamp;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.AccessDeniedException;

/** A delegated view never impersonates its owner or reconstructs an unseen queue. */
@Service
public class CollaborationPriorities {
    public record Priority(UUID viewerId,UUID ownerId,String ownerName,List<String> editableKeys,boolean delegated,UUID token,boolean ready,String notice) {}
    public record View(PersonalCollaborationQueue.Page page,Priority priority) {}
    record Person(UUID id,String name,String email) {}
    record Rank(UUID id,long position,Timestamp reopened) {}
    record Scope(Map<UUID,PersonalCollaborationQueue.Card> cards,Set<UUID> writable) {}
    private final JdbcTemplate db;
    private final PersonalCollaborationQueue queue;
    private final CollaborationRepository reviews;
    private final com.nextaicommerce.platform.web.WorkspaceAccessRepository accounts;
    public CollaborationPriorities(JdbcTemplate db,PersonalCollaborationQueue queue,CollaborationRepository reviews,com.nextaicommerce.platform.web.WorkspaceAccessRepository accounts){this.db=db;this.queue=queue;this.reviews=reviews;this.accounts=accounts;}

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public View view(String actor,boolean staff,String scope,String query,UUID owner){return view(actor,staff,scope,query,owner,null,null);}
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public View view(String actor,boolean staff,String scope,String query,UUID owner,UUID account,UUID store){
        context(null,actor);Person viewer=person(actor);
        if(!Set.of("ASSIGNED","ACTIVE","PRIVATE","CLOSED").contains(scope))throw new IllegalArgumentException("Choose a conversation view.");
        if(owner!=null&&!Set.of("ASSIGNED","ACTIVE").contains(scope))throw new IllegalArgumentException("This view has no person-specific priority.");
        if(owner==null||owner.equals(viewer.id()))return own(viewer,actor,staff,scope,query,null);
        validateScope(actor,staff,account,store);
        return delegated(viewer,owner,actor,staff,query,null,null,null,false,account,store,null);
    }

    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public View move(String actor,boolean staff,String scope,UUID owner,PersonalCollaborationQueue.Key moving,PersonalCollaborationQueue.Key target,long revision,UUID token,boolean after){return move(actor,staff,scope,owner,moving,target,revision,token,after,null,null,null);}
    @Transactional(isolation=Isolation.REPEATABLE_READ)
    public View move(String actor,boolean staff,String scope,UUID owner,PersonalCollaborationQueue.Key moving,PersonalCollaborationQueue.Key target,long revision,UUID token,boolean after,UUID account,UUID store,Collection<UUID> visible){
        context(null,actor);Person viewer=person(actor);
        if(!Set.of("ASSIGNED","ACTIVE").contains(scope))throw new IllegalArgumentException("This view has no ranked priority.");
        if(owner==null||owner.equals(viewer.id())){
            var updated=queue.load(actor,staff,moving,target,revision,after);
            return own(viewer,actor,staff,scope,"",updated);
        }
        if(!"REVIEW".equals(moving.type())||!"REVIEW".equals(target.type()))throw new AccessDeniedException("Native task priorities cannot be delegated.");
        validateScope(actor,staff,account,store);
        if(visible==null||visible.isEmpty()||visible.size()>2000)throw new IllegalArgumentException("Refresh the visible priority scope before moving a conversation.");
        return delegated(viewer,owner,actor,staff,"",moving.id(),target.id(),token,after,account,store,new LinkedHashSet<>(visible));
    }

    private View own(Person viewer,String actor,boolean staff,String scope,String query,PersonalCollaborationQueue.Page updated){
        if(!Set.of("ASSIGNED","ACTIVE").contains(scope))return new View(queue.view(actor,staff,scope,query),new Priority(viewer.id(),viewer.id(),viewer.name(),List.of(),false,null,false,"This view is not ranked."));
        var ranked=updated==null?queue.load(actor,staff,null,null,null):updated;
        var active=ranked.rows().stream().filter(r->!r.card().closed()).toList();
        PersonalCollaborationQueue.Page page;
        if("ASSIGNED".equals(scope))page=new PersonalCollaborationQueue.Page(active,ranked.revision());
        else{
            var positions=new HashMap<PersonalCollaborationQueue.Key,Integer>();active.forEach(r->positions.put(r.card().key(),r.position()));
            var all=queue.view(actor,staff,"ACTIVE","");
            var rows=all.rows().stream().map(r->new PersonalCollaborationQueue.Row(r.card(),positions.get(r.card().key())))
                .sorted(Comparator.comparing((PersonalCollaborationQueue.Row r)->r.position()==null?Integer.MAX_VALUE:r.position()).thenComparing(r->r.card().created(),Comparator.reverseOrder())).toList();
            page=new PersonalCollaborationQueue.Page(rows,ranked.revision());
        }
        var editable=active.stream().map(r->key(r.card())).toList();
        return new View(queue.search(page,actor,query),new Priority(viewer.id(),viewer.id(),viewer.name(),editable,false,null,true,""));
    }

    private View delegated(Person viewer,UUID ownerId,String actor,boolean staff,String query,UUID moving,UUID anchor,UUID token,boolean after,UUID account,UUID store,Set<UUID> visible){
        Scope scope=scope(ownerId,actor,staff,account,store);
        if(moving!=null&&(!scope.writable().contains(moving)||!scope.writable().contains(anchor)))throw new AccessDeniedException("Both conversations must be assigned to this teammate and managed by you.");
        if(scope.cards().isEmpty())return new View(new PersonalCollaborationQueue.Page(List.of(),0),new Priority(viewer.id(),ownerId,"",List.of(),true,null,false,"No shared assigned conversations in this scope."));
        Person owner=person(ownerId);
        if(moving!=null&&(!visible.contains(moving)||!visible.contains(anchor)||!scope.writable().containsAll(visible)))throw new AccessDeniedException("The visible priority scope changed.");
        Set<UUID> writes=moving==null?scope.writable():visible;
        boolean failed=false;
        try{
            capability(actor,owner.id(),scope.cards().keySet(),writes);
            var first=scope.cards().get(moving==null?scope.cards().keySet().iterator().next():moving);context(first.account(),actor);
            UUID actual=header(owner.id(),moving!=null);
            if(moving!=null&&(actual==null||token==null||!token.equals(actual)))throw new CollaborationTaskQueueRepository.QueueChanged();
            var ranks=readRanks(owner.id(),scope.cards(),actor);
            var valid=new LinkedHashMap<UUID,Rank>();
            ranks.values().stream().sorted(Comparator.comparingLong(Rank::position)).forEach(r->{if(Objects.equals(r.reopened(),scope.cards().get(r.id()).reopened()))valid.put(r.id(),r);});
            if(moving!=null){
                if(!valid.containsKey(moving)||!valid.containsKey(anchor))throw new CollaborationTaskQueueRepository.QueueChanged();
                // Consistent queue -> review lock order; a concurrent source change aborts this snapshot.
                for(UUID id:java.util.stream.Stream.of(moving,anchor).distinct().sorted().toList()){
                    var card=scope.cards().get(id);context(card.account(),actor);
                    if(db.queryForList("SELECT id FROM collaboration_reviews WHERE tenant_id=? AND id=? AND collaboration_priority_review_scope(id,?,true) FOR UPDATE",UUID.class,card.account(),id,owner.id()).isEmpty())throw new CollaborationTaskQueueRepository.QueueChanged();
                }
                if(!valid.keySet().containsAll(writes))throw new CollaborationTaskQueueRepository.QueueChanged();
                var writable=valid.values().stream().filter(r->writes.contains(r.id())).toList();
                var changes=moveSlots(writable,moving,anchor,after);
                for(var change:changes.entrySet()){
                    context(scope.cards().get(change.getKey()).account(),actor);
                    if(db.update("UPDATE collaboration_personal_queue_entries SET position=? WHERE user_id=? AND review_id=? AND task_id IS NULL",change.getValue(),owner.id(),change.getKey())!=1)throw new CollaborationTaskQueueRepository.QueueChanged();
                }
                if(!changes.isEmpty()){
                    var card=scope.cards().get(moving);context(card.account(),actor);
                    if(db.update("UPDATE collaboration_personal_queues SET revision=revision+1 WHERE user_id=? AND revision_token=?",owner.id(),actual)!=1)throw new CollaborationTaskQueueRepository.QueueChanged();
                    reviews.reply(card.account(),moving,actor,viewer.name()+" changed "+owner.name()+"'s priority for this conversation.","TEAM_CHAT",null,List.of());
                    actual=header(owner.id(),false);ranks=readRanks(owner.id(),scope.cards(),actor);valid.clear();
                    ranks.values().stream().sorted(Comparator.comparingLong(Rank::position)).forEach(r->{if(Objects.equals(r.reopened(),scope.cards().get(r.id()).reopened()))valid.put(r.id(),r);});
                }
            }
            var ordered=new ArrayList<PersonalCollaborationQueue.Row>();
            valid.values().forEach(r->ordered.add(new PersonalCollaborationQueue.Row(scope.cards().get(r.id()),ordered.size()+1)));
            scope.cards().values().stream().filter(c->!valid.containsKey(c.key().id())).sorted(Comparator.comparing(PersonalCollaborationQueue.Card::created)).forEach(c->ordered.add(new PersonalCollaborationQueue.Row(c,null)));
            var editable=actual==null?List.<String>of():valid.keySet().stream().filter(scope.writable()::contains).map(id->"REVIEW"+id).toList();
            String notice=actual==null?"This teammate has not initialized their personal queue yet.":valid.size()<scope.cards().size()?"Some shared conversations are not ranked yet or were reopened; they remain read-only.":editable.isEmpty()?"You can view this priority order but cannot change these conversations.":"";
            return new View(queue.search(new PersonalCollaborationQueue.Page(ordered,0),actor,query),new Priority(viewer.id(),owner.id(),owner.name(),editable,true,actual,actual!=null&&!valid.isEmpty(),notice));
        }catch(RuntimeException ex){failed=true;throw ex;}
        finally{try{clearCapability();}catch(RuntimeException cleanup){if(!failed)throw cleanup;}}
    }

    /** Exchange only existing eligible slots; never shift an unseen/readonly queue entry. */
    static Map<UUID,Long> moveSlots(List<Rank> ranks,UUID moving,UUID anchor,boolean after){
        var sorted=ranks.stream().sorted(Comparator.comparingLong(Rank::position)).toList();
        var ids=new ArrayList<>(sorted.stream().map(Rank::id).toList());
        if(!ids.contains(moving)||!ids.contains(anchor))throw new CollaborationTaskQueueRepository.QueueChanged();
        if(moving.equals(anchor))return Map.of();
        ids.remove(moving);ids.add(ids.indexOf(anchor)+(after?1:0),moving);
        var old=new HashMap<UUID,Long>();sorted.forEach(r->old.put(r.id(),r.position()));var changes=new LinkedHashMap<UUID,Long>();
        for(int i=0;i<ids.size();i++)if(!Objects.equals(old.get(ids.get(i)),sorted.get(i).position()))changes.put(ids.get(i),sorted.get(i).position());
        return changes;
    }

    private Scope scope(UUID owner,String actor,boolean staff,UUID selectedAccount,UUID selectedStore){
        var visible=queue.view(actor,staff,"ACTIVE","");var candidates=new LinkedHashMap<UUID,PersonalCollaborationQueue.Card>();
        for(var row:visible.rows())if("REVIEW".equals(row.card().key().type())&&row.card().account()!=null&&(selectedAccount==null||selectedAccount.equals(row.card().account())))candidates.put(row.card().key().id(),row.card());
        var cards=new LinkedHashMap<UUID,PersonalCollaborationQueue.Card>();var writable=new HashSet<UUID>();
        var byAccount=new LinkedHashMap<UUID,List<UUID>>();candidates.values().forEach(c->byAccount.computeIfAbsent(c.account(),id->new ArrayList<>()).add(c.key().id()));
        byAccount.forEach((account,ids)->{
            context(account,actor);
            for(int offset=0;offset<ids.size();offset+=200){
                var batch=ids.subList(offset,Math.min(offset+200,ids.size()));var args=new ArrayList<Object>();args.add(owner);args.add(owner);args.add(account);args.add(selectedStore);args.add(selectedStore);args.addAll(batch);
                db.query("SELECT id,collaboration_priority_review_scope(id,?,false),collaboration_priority_review_scope(id,?,true) FROM collaboration_reviews review WHERE tenant_id=? AND (?::uuid IS NULL OR ("+CollaborationRepository.sourceStoreExpression()+")=?::uuid OR (review.marketplace_connection_id IS NULL AND review.subject_type NOT IN ('ORDER','MARKETPLACE_SKU'))) AND id IN ("+String.join(",",Collections.nCopies(batch.size(),"?"))+")",rs->{while(rs.next())if(rs.getBoolean(2)){UUID id=rs.getObject(1,UUID.class);cards.put(id,candidates.get(id));if(rs.getBoolean(3))writable.add(id);}return null;},args.toArray());
            }
        });
        if(cards.size()>2000)throw new IllegalArgumentException("Choose a narrower account scope for this priority view.");
        return new Scope(cards,writable);
    }
    private void validateScope(String actor,boolean staff,UUID account,UUID store){
        if(store!=null&&account==null)throw new IllegalArgumentException("Choose an account for the store priority scope.");
        if(account==null)return;
        var allowed=accounts.listAccountOptions(actor,staff).stream().filter(a->a.id().equals(account)).findFirst().orElseThrow(()->new AccessDeniedException("Priority account unavailable."));
        if(store!=null&&allowed.stores().stream().noneMatch(s->s.id().equals(store)))throw new AccessDeniedException("Priority store unavailable.");
    }
    private Map<UUID,Rank> readRanks(UUID owner,Map<UUID,PersonalCollaborationQueue.Card> cards,String actor){
        var result=new HashMap<UUID,Rank>();var grouped=new LinkedHashMap<UUID,List<UUID>>();cards.values().forEach(c->grouped.computeIfAbsent(c.account(),id->new ArrayList<>()).add(c.key().id()));
        grouped.forEach((account,ids)->{context(account,actor);for(int offset=0;offset<ids.size();offset+=200){var batch=ids.subList(offset,Math.min(offset+200,ids.size()));var args=new ArrayList<Object>();args.add(owner);args.addAll(batch);for(var rank:db.query("SELECT review_id,position,observed_reopen FROM collaboration_personal_queue_entries WHERE user_id=? AND task_id IS NULL AND review_id IN ("+String.join(",",Collections.nCopies(batch.size(),"?"))+") ORDER BY position",(rs,n)->new Rank(rs.getObject(1,UUID.class),rs.getLong(2),rs.getTimestamp(3)),args.toArray()))result.put(rank.id(),rank);}});
        return result;
    }
    private UUID header(UUID owner,boolean lock){var tokens=db.query("SELECT revision_token FROM collaboration_personal_queues WHERE user_id=?"+(lock?" FOR UPDATE":""),(rs,n)->rs.getObject(1,UUID.class),owner);return tokens.isEmpty()?null:tokens.getFirst();}
    private Person person(String email){var rows=db.query("SELECT id,display_name,email FROM app_users WHERE lower(email)=lower(?) AND status='ACTIVE'",(rs,n)->new Person(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3)),email);if(rows.size()!=1)throw new AccessDeniedException("Active user required.");return rows.getFirst();}
    private Person person(UUID id){var rows=db.query("SELECT id,display_name,email FROM app_users WHERE id=? AND status='ACTIVE'",(rs,n)->new Person(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3)),id);if(rows.size()!=1)throw new AccessDeniedException("Active assignee required.");return rows.getFirst();}
    private void context(UUID account,String actor){db.queryForObject("SELECT set_config('app.user_email',?,true)",String.class,actor);if(account!=null)db.queryForObject("SELECT set_config('app.tenant_id',?,true)",String.class,account.toString());}
    private void capability(String actor,UUID owner,Collection<UUID> read,Collection<UUID> write){setting("app.priority_actor",actor);setting("app.priority_target_user",owner.toString());setting("app.priority_read_reviews",csv(read));setting("app.priority_write_reviews",csv(write));}
    private void clearCapability(){for(String name:List.of("app.priority_actor","app.priority_target_user","app.priority_read_reviews","app.priority_write_reviews"))setting(name,"");}
    private void setting(String name,String value){db.queryForObject("SELECT set_config(?,?,true)",String.class,name,value);}
    private static String csv(Collection<UUID> ids){return ids.stream().map(UUID::toString).sorted().collect(java.util.stream.Collectors.joining(","));}
    private static String key(PersonalCollaborationQueue.Card card){return card.key().type()+card.key().id();}
}
