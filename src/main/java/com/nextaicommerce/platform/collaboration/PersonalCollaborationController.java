package com.nextaicommerce.platform.collaboration;

import com.nextaicommerce.platform.web.PageController;
import com.nextaicommerce.platform.web.AccountSelectionController;
import jakarta.servlet.http.HttpSession;
import java.util.UUID;
import org.springframework.http.*;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

@Controller
class PersonalCollaborationController {
    private final PersonalCollaborationQueue queue;
    private final PersonalCollaborationActions actions;
    private final CollaborationRepository reviews;
    private final com.nextaicommerce.platform.web.WorkspaceAccessRepository accounts;
    private final CollaborationDeletion deletion;
    private final CollaborationWatchers watchers;
    private final CollaborationPriorities priorities;
    PersonalCollaborationController(PersonalCollaborationQueue queue, PersonalCollaborationActions actions, CollaborationRepository reviews,com.nextaicommerce.platform.web.WorkspaceAccessRepository accounts){this(queue,actions,reviews,accounts,null,null);}
    PersonalCollaborationController(PersonalCollaborationQueue queue, PersonalCollaborationActions actions, CollaborationRepository reviews,com.nextaicommerce.platform.web.WorkspaceAccessRepository accounts,CollaborationDeletion deletion){this(queue,actions,reviews,accounts,deletion,null);}
    PersonalCollaborationController(PersonalCollaborationQueue queue, PersonalCollaborationActions actions, CollaborationRepository reviews,com.nextaicommerce.platform.web.WorkspaceAccessRepository accounts,CollaborationDeletion deletion,CollaborationWatchers watchers){this(queue,actions,reviews,accounts,deletion,watchers,null);}
    @org.springframework.beans.factory.annotation.Autowired
    PersonalCollaborationController(PersonalCollaborationQueue queue, PersonalCollaborationActions actions, CollaborationRepository reviews,com.nextaicommerce.platform.web.WorkspaceAccessRepository accounts,CollaborationDeletion deletion,CollaborationWatchers watchers,CollaborationPriorities priorities){this.queue=queue;this.actions=actions;this.reviews=reviews;this.accounts=accounts;this.deletion=deletion;this.watchers=watchers;this.priorities=priorities;}
    @GetMapping(value="/app/collaboration",params={"!view","!threadId","!entityType","!subjectType","!subjectKey"})
    String personal(Authentication auth,HttpSession session,Model model){
        PageController.addTenantModel(session,model); PageController.addAccessModel(auth,model);
        model.addAttribute("personalUser",auth.getName());model.addAttribute("members",java.util.List.of());
        model.addAttribute("collaborationAccounts",accounts.listAccountOptions(auth.getName(),staff(auth)));
        return "personal-collaboration";
    }
    private boolean staff(Authentication auth){return auth.getAuthorities().stream().anyMatch(a->a.getAuthority().equals("ROLE_PLATFORM_ADMIN"));}
    ResponseEntity<?> data(String q,String scope,Authentication auth){return data(q,scope,null,null,null,auth);}
    @GetMapping("/app/collaboration/personal/data") @ResponseBody
    ResponseEntity<?> data(@RequestParam(defaultValue="") String q,@RequestParam(defaultValue="ASSIGNED") String scope,@RequestParam(required=false) UUID priorityUser,@RequestParam(required=false) UUID priorityAccount,@RequestParam(required=false) UUID priorityStore,Authentication auth){
        if(priorities==null)return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(presentation(queue.view(auth.getName(),staff(auth),scope,q),auth));
        var view=priorities.view(auth.getName(),staff(auth),scope,q,priorityUser,priorityAccount,priorityStore);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(presentation(view.page(),auth,view.priority()));
    }
    record Presentation(java.util.List<PersonalCollaborationQueue.Row> rows,long revision,
            java.util.Map<UUID,CollaborationRepository.Review> reviews,java.util.Map<UUID,String> pictures,java.util.Map<String,java.util.List<String>> closedGroups,java.util.Map<String,java.time.Instant> dates,java.util.List<CollaborationCompletionWindow> windows,java.util.Set<UUID> editableAccounts,java.util.Map<String,java.util.List<CollaborationPerson>> peopleByCard,java.util.Set<UUID> deletableReviews,java.util.Map<String,CollaborationWatchers.Loop> loopByCard,java.util.Map<String,CollaborationRepository.Indicators> indicatorsByCard,CollaborationPriorities.Priority priority) {}
    private Presentation presentation(PersonalCollaborationQueue.Page page,Authentication auth){return presentation(page,auth,null);}
    private Presentation presentation(PersonalCollaborationQueue.Page page,Authentication auth,CollaborationPriorities.Priority priority){
        var details=new java.util.LinkedHashMap<UUID,CollaborationRepository.Review>();
        var pictures=new java.util.HashMap<UUID,String>();
        var grouped=new java.util.HashMap<UUID,java.util.List<CollaborationRepository.Review>>();
        var requested=new java.util.LinkedHashMap<UUID,java.util.Map<UUID,java.util.List<UUID>>>();
        for(var row:page.rows()){
            var c=row.card();
            if(c.sourceRestricted()&&c.contextAccount()!=null&&accounts.accountLogo(c.contextAccount())!=null)pictures.put(c.key().id(),"/app/collaboration/personal/tasks/"+c.key().id()+"/account-logo");
            UUID reviewId=c.key().type().equals("REVIEW")?c.key().id():c.alias();
            if(reviewId!=null&&c.account()!=null)requested.computeIfAbsent(c.account(),id->new java.util.LinkedHashMap<>())
                .computeIfAbsent(reviewId,id->new java.util.ArrayList<>()).add(c.key().id());
        }
        requested.forEach((account,ids)->{
            // Bound parameter count; no cross-request cache of permissions or mutable task state.
            var keys=new java.util.ArrayList<>(ids.keySet());
            for(int offset=0;offset<keys.size();offset+=200){
                for(var review:reviews.reviewsByIds(account,keys.subList(offset,Math.min(offset+200,keys.size())),auth.getName())){
                    ids.get(review.id()).forEach(key->details.put(key,review));
                    grouped.computeIfAbsent(account,id->new java.util.ArrayList<>()).add(review);
                }
            }
        });
        grouped.forEach((account,items)->{
            var artwork=reviews.pictures(account,items,auth.getName());
            details.forEach((key,review)->{if(artwork.containsKey(review.id())){String url=artwork.get(review.id());
                pictures.put(key,url.matches("/app/catalog/products/[0-9a-fA-F-]{36}/image")?"/app/collaboration/personal/context/"+review.id()+"/picture":url);
            }});
        });
        var people=new java.util.LinkedHashMap<String,java.util.List<CollaborationPerson>>();
        var taskPeople=queue.taskPeopleByCard(page,auth.getName());if(taskPeople!=null)people.putAll(taskPeople);
        grouped.forEach((account,items)->{
            for(int offset=0;offset<items.size();offset+=200){
                var ids=items.subList(offset,Math.min(offset+200,items.size())).stream().map(CollaborationRepository.Review::id).toList();
                var projected=reviews.peopleByReview(account,ids,auth.getName());
                if(projected!=null)for(var row:page.rows())if(row.card().key().type().equals("REVIEW")&&projected.containsKey(row.card().key().id()))
                    people.put("REVIEW"+row.card().key().id(),projected.get(row.card().key().id()));
            }
        });
        var buckets=new java.util.LinkedHashMap<String,java.util.List<String>>();
        var windows=CollaborationCompletionWindow.at(java.time.Instant.now(),java.time.ZoneId.of("America/Los_Angeles"));
        var closed=page.rows();
        var dates=new java.util.LinkedHashMap<String,java.time.Instant>();
        closed.forEach(r->dates.put(r.card().key().type()+r.card().key().id(),(r.card().closed()?r.card().lastActivity():r.card().created()).toInstant()));
        for(var window:windows){
            var ids=closed.stream().skip(5).filter(r->window.contains(dates.get(r.card().key().type()+r.card().key().id())))
                .map(r->r.card().key().type()+r.card().key().id()).toList();
            if(!ids.isEmpty())buckets.put(window.key(),ids);
        }
        var editable=accounts.listAccountOptions(auth.getName(),staff(auth)).stream().map(com.nextaicommerce.platform.web.WorkspaceAccessRepository.AccountOption::id)
            .filter(id->accounts.canOperateAccount(id,auth.getName())).collect(java.util.stream.Collectors.toSet());
        var deletable=new java.util.HashSet<UUID>();
        if(deletion!=null)grouped.forEach((account,items)->{
            if(accounts.canOperateAccount(account,auth.getName()))deletable.addAll(deletion.eligible(account,auth.getName(),items.stream().map(CollaborationRepository.Review::id).toList()));
        });
        var loops=new java.util.HashMap<String,CollaborationWatchers.Loop>();
        if(watchers!=null)grouped.forEach((account,items)->{
            var unique=items.stream().map(CollaborationRepository.Review::id).distinct().toList();
            for(int offset=0;offset<unique.size();offset+=200){
                var batch=watchers.loops(account,unique.subList(offset,Math.min(offset+200,unique.size())),auth.getName());
                page.rows().stream().map(PersonalCollaborationQueue.Row::card).filter(c->"REVIEW".equals(c.key().type())&&account.equals(c.account())).forEach(c->{
                    var loop=batch.get(c.key().id());if(loop==null)return;String key="REVIEW"+c.key().id();loops.put(key,loop);
                    var merged=new java.util.LinkedHashMap<UUID,CollaborationPerson>();
                    people.getOrDefault(key,java.util.List.of()).stream().filter(CollaborationPerson::assigned).forEach(p->merged.put(p.id(),new CollaborationPerson(p.id(),p.displayName(),true,false,p.photoUrl())));
                    loop.people().forEach(p->merged.put(p.id(),new CollaborationPerson(p.id(),p.displayName(),merged.containsKey(p.id()),true,p.photoUrl())));
                    people.put(key,java.util.List.copyOf(merged.values()));
                });
            }
        });
        var indicators=new java.util.HashMap<String,CollaborationRepository.Indicators>();
        var taskIndicators=queue.taskIndicatorsByCard(page,auth.getName());if(taskIndicators!=null)indicators.putAll(taskIndicators);
        grouped.forEach((account,items)->{
            var ids=items.stream().map(CollaborationRepository.Review::id).distinct().toList();
            for(int offset=0;offset<ids.size();offset+=200){
                var batch=reviews.indicatorsByReview(account,ids.subList(offset,Math.min(offset+200,ids.size())),auth.getName());
                if(batch!=null)for(var row:page.rows())if("REVIEW".equals(row.card().key().type())&&account.equals(row.card().account())){
                    var value=batch.get(row.card().key().id());if(value!=null)indicators.put("REVIEW"+row.card().key().id(),value);
                }
            }
        });
        return new Presentation(page.rows(),page.revision(),details,pictures,buckets,dates,windows,editable,people,deletable,loops,indicators,priority);
    }
    @GetMapping("/app/collaboration/personal/tasks/{id}/account-logo") @ResponseBody
    ResponseEntity<byte[]> taskLogo(@PathVariable UUID id,Authentication auth){
        var card=queue.authorized(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key("TASK",id));
        if(card.contextAccount()==null)return ResponseEntity.notFound().build();
        var logo=accounts.accountLogo(card.contextAccount());if(logo==null)return ResponseEntity.notFound().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(logo.contentType())).header("X-Content-Type-Options","nosniff").body(logo.bytes());
    }

    ResponseEntity<?> position(String type,UUID id,String targetType,UUID target,long revision,String placement,Authentication auth){return position(type,id,targetType,target,revision,placement,"ASSIGNED",null,null,null,null,null,auth);}
    @PostMapping("/app/collaboration/personal/position") @ResponseBody
    ResponseEntity<?> position(@RequestParam String type,@RequestParam UUID id,@RequestParam String targetType,
            @RequestParam UUID target,@RequestParam(defaultValue="0") long revision,@RequestParam(defaultValue="BEFORE") String placement,
            @RequestParam(defaultValue="ASSIGNED") String scope,@RequestParam(required=false) UUID priorityUser,@RequestParam(required=false) UUID priorityToken,@RequestParam(required=false) UUID priorityAccount,@RequestParam(required=false) UUID priorityStore,@RequestParam(required=false) java.util.List<UUID> priorityReviews,Authentication auth){
        if(priorities==null)return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(presentation(queue.load(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key(type,id),new PersonalCollaborationQueue.Key(targetType,target),revision,"AFTER".equals(placement)),auth));
        var view=priorities.move(auth.getName(),staff(auth),scope,priorityUser,new PersonalCollaborationQueue.Key(type,id),new PersonalCollaborationQueue.Key(targetType,target),revision,priorityToken,"AFTER".equals(placement),priorityAccount,priorityStore,priorityReviews);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(presentation(view.page(),auth,view.priority()));
    }
    @PostMapping("/app/collaboration/personal/open-source")
    String source(@RequestParam UUID id,@RequestParam String returnTo,Authentication auth,HttpSession session){
        var card=queue.authorized(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key("REVIEW",id));
        if(card.account()==null)throw new org.springframework.security.access.AccessDeniedException("Source unavailable.");
        var review=reviews.review(card.account(),id,auth.getName());
        if(review==null)throw new org.springframework.security.access.AccessDeniedException("Source unavailable.");
        if(!returnTo.startsWith("/app/")||returnTo.contains("\\")||returnTo.contains("\r")||returnTo.contains("\n"))throw new IllegalArgumentException("Choose an application source.");
        var option=accounts.listAccountOptions(auth.getName(),staff(auth)).stream().filter(a->a.id().equals(card.account())).findFirst()
            .orElseThrow(()->new org.springframework.security.access.AccessDeniedException("Source unavailable."));
        var store=option.stores().stream().filter(s->s.id().equals(review.storeId())).findFirst().orElse(null);
        if(review.storeId()!=null&&store==null)throw new org.springframework.security.access.AccessDeniedException("Source store access required.");
        session.setAttribute(AccountSelectionController.TENANT_ID,option.id());session.setAttribute(AccountSelectionController.TENANT_NAME,option.name());
        if(store==null){session.removeAttribute(AccountSelectionController.STORE_ID);session.removeAttribute(AccountSelectionController.STORE_NAME);}
        else{session.setAttribute(AccountSelectionController.STORE_ID,store.id());session.setAttribute(AccountSelectionController.STORE_NAME,store.name());}
        if("SHIPMENT".equals(review.subjectType())&&returnTo.startsWith("/app/receiving")&&review.subjectKey()!=null){
            try{return "redirect:/app/receiving/"+UUID.fromString(review.subjectKey());}catch(IllegalArgumentException ignored){/* Non-receiving shipment keys retain their source URL. */}
        }
        return "redirect:"+returnTo;
    }

    @PostMapping("/app/collaboration/personal/open-review")
    String openReview(@RequestParam UUID id,Authentication auth,HttpSession session){
        var key=new PersonalCollaborationQueue.Key("REVIEW",id);
        var card=queue.authorized(auth.getName(),staff(auth),key);
        if (!card.account().equals(session.getAttribute(AccountSelectionController.TENANT_ID))) {
            session.setAttribute(AccountSelectionController.TENANT_ID,card.account());
            session.setAttribute(AccountSelectionController.TENANT_NAME,card.context());
            session.removeAttribute(AccountSelectionController.STORE_ID);
            session.removeAttribute(AccountSelectionController.STORE_NAME);
        }
        return "redirect:/app/collaboration?threadId="+id;
    }

    @PostMapping("/app/collaboration/personal/reviews/{id}/assignees") @ResponseBody
    Object assign(@PathVariable UUID id,@RequestParam(required=false) java.util.Set<UUID> people,@RequestParam(required=false) java.time.Instant expectedUpdatedAt,Authentication auth){
        return actions.assign(auth.getName(),staff(auth),id,people==null?java.util.Set.of():people,expectedUpdatedAt);
    }
    @PostMapping("/app/collaboration/personal/reviews/{id}/due-date") @ResponseBody
    Object due(@PathVariable UUID id,@RequestParam(required=false) String dueDate,
            @RequestParam(defaultValue="America/Los_Angeles") String timeZone,Authentication auth){
        return actions.due(auth.getName(),staff(auth),id,dueDate==null||dueDate.isBlank()?null:java.time.LocalDate.parse(dueDate),timeZone);
    }

    @GetMapping("/app/collaboration/personal/members") @ResponseBody
    Object members(@RequestParam UUID account,@RequestParam(required=false) UUID review,Authentication auth){
        if(!accounts.canOperateAccount(account,auth.getName()))throw new org.springframework.security.access.AccessDeniedException("Task creation is unavailable.");
        if(review!=null){var card=queue.authorized(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key("REVIEW",review));if(!account.equals(card.account()))throw new org.springframework.security.access.AccessDeniedException("Account scope changed.");}
        return review==null?reviews.members(account):watchers.choices(account,reviews.membersForReview(account,review,auth.getName()));
    }
    record AssignmentSelection(java.util.List<CollaborationWatchers.Choice> choices,java.util.Set<UUID> selected,java.time.Instant updatedAt,CollaborationRepository.Review review){}
    @GetMapping("/app/collaboration/personal/reviews/{id}/assignees") @ResponseBody
    ResponseEntity<?> assigneeChoices(@PathVariable UUID id,Authentication auth){
        var card=queue.authorized(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key("REVIEW",id));
        if(!accounts.canOperateAccount(card.account(),auth.getName()))throw new org.springframework.security.access.AccessDeniedException("Account editing access required.");
        var review=reviews.review(card.account(),id,auth.getName());if(review==null||review.messageCount()==review.privateNoteCount())throw new org.springframework.security.access.AccessDeniedException("Team conversation required.");
        var choices=watchers.choices(card.account(),reviews.membersForReview(card.account(),id,auth.getName()));
        var emails=java.util.Arrays.stream(java.util.Objects.toString(review.assigneeEmail(),"").toLowerCase(java.util.Locale.ROOT).split(",")).map(String::strip).collect(java.util.stream.Collectors.toSet());
        var selected=choices.stream().filter(m->emails.contains(m.email().toLowerCase(java.util.Locale.ROOT))).map(CollaborationWatchers.Choice::id).collect(java.util.stream.Collectors.toSet());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new AssignmentSelection(choices,selected,review.updatedAt(),review));
    }
    @GetMapping("/app/collaboration/personal/reviews/{id}/watchers") @ResponseBody
    ResponseEntity<?> watcherChoices(@PathVariable UUID id,Authentication auth){
        var card=queue.authorized(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key("REVIEW",id));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(watchers.selection(card.account(),id,auth.getName()));
    }
    @PostMapping("/app/collaboration/personal/reviews/{id}/watchers") @ResponseBody
    ResponseEntity<?> watchers(@PathVariable UUID id,@RequestParam(required=false) java.util.Set<UUID> people,@RequestParam long revision,Authentication auth){
        var card=queue.authorized(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key("REVIEW",id));
        try{return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(watchers.replace(card.account(),id,auth.getName(),people==null?java.util.Set.of():people,revision));}
        catch(IllegalArgumentException ex){return ResponseEntity.status(409).cacheControl(CacheControl.noStore()).body(java.util.Map.of("error",ex.getMessage()));}
    }
    @GetMapping("/app/collaboration/personal/accounts/{account}/members/{member}/picture") @ResponseBody
    ResponseEntity<byte[]> memberPhoto(@PathVariable UUID account,@PathVariable UUID member,Authentication auth){
        var picture=watchers.photo(account,member,auth.getName(),staff(auth));if(picture==null)return ResponseEntity.notFound().build();
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).contentType(MediaType.parseMediaType(picture.type())).header("X-Content-Type-Options","nosniff").body(picture.bytes());
    }
    @PostMapping("/app/collaboration/personal/create") @ResponseBody
    ResponseEntity<?> create(@RequestParam UUID account,@RequestParam(required=false) UUID store,
            @RequestParam String title,@RequestParam(defaultValue="") String description,
            @RequestParam(required=false) java.util.Set<UUID> people,@RequestParam(required=false) String dueDate,
            @RequestParam(defaultValue="America/Los_Angeles") String timeZone,@RequestParam(required=false) java.util.List<org.springframework.web.multipart.MultipartFile> attachments,Authentication auth){
        try{
            actions.create(auth.getName(),staff(auth),account,store,title,description,people==null?java.util.Set.of():people,
                dueDate==null||dueDate.isBlank()?null:java.time.LocalDate.parse(dueDate),timeZone,CollaborationController.attachments(attachments));
            return ResponseEntity.ok(java.util.Map.of("url","/app/collaboration"));
        }catch(IllegalArgumentException ex){return ResponseEntity.badRequest().body(java.util.Map.of("error",ex.getMessage()));}
    }

    @PostMapping("/app/collaboration/personal/reviews/{id}/delete") @ResponseBody
    ResponseEntity<?> delete(@PathVariable UUID id,Authentication auth){
        var card=queue.authorized(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key("REVIEW",id));
        if(!accounts.canOperateAccount(card.account(),auth.getName()))throw new org.springframework.security.access.AccessDeniedException("Account editing access required.");
        try{deletion.delete(card.account(),id,auth.getName());return ResponseEntity.noContent().build();}
        catch(org.springframework.dao.DataIntegrityViolationException ex){return ResponseEntity.status(409).body(java.util.Map.of("error","This conversation has linked work and cannot be deleted."));}
        catch(IllegalArgumentException ex){return ResponseEntity.status(409).cacheControl(CacheControl.noStore()).body(java.util.Map.of("error",ex.getMessage()));}
    }

    @PostMapping("/app/collaboration/personal/state") @ResponseBody
    ResponseEntity<Void> state(@RequestParam String type,@RequestParam UUID id,@RequestParam boolean close,@RequestParam(required=false) String closeReason,@RequestParam(required=false) String closeNote,Authentication auth){
        actions.change(auth.getName(),staff(auth),new PersonalCollaborationQueue.Key(type,id),close,closeReason,closeNote);
        return ResponseEntity.noContent().build();
    }
    @ExceptionHandler({CollaborationTaskQueueRepository.QueueChanged.class,org.springframework.dao.CannotSerializeTransactionException.class})
    ResponseEntity<?> changed(){return ResponseEntity.status(409).build();}
}
