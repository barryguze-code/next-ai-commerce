(() => {
    const root = document.querySelector('#personal-queue');
    if (!root) return;
    // One inert shadow surface: snapshots never enter table/widget initialization or live queries.
    const dragPreview=document.createElement('div');dragPreview.hidden=true;dragPreview.inert=true;
    dragPreview.setAttribute('aria-hidden','true');dragPreview.style.cssText='position:fixed;left:0;top:0;pointer-events:none;opacity:.9;z-index:4;';
    const dragPreviewContent=dragPreview.attachShadow({mode:'closed'});root.append(dragPreview);
    const account = {value:''}, search = root.querySelector('#personal-search');
    const size = root.querySelector('#personal-size'), status = root.querySelector('#personal-status');
    const storage = 'collaboration.personal.' + root.dataset.user;
    const tabFrame=root.querySelector('.collaboration-view-tabs');if(tabFrame){const syncSearch=()=>{const width=tabFrame.getBoundingClientRect().width;if(width>0)root.style.setProperty('--collaboration-tab-width',width+'px');};new ResizeObserver(syncSearch).observe(tabFrame);syncSearch();}
    let filters = {};
    try { filters = JSON.parse(sessionStorage.getItem(storage)) || {}; } catch {}
    search.value = filters.search || '';
    try { size.value = Math.max(1,Math.min(50,Number(localStorage.getItem(storage+'.initialRows'))||Number(filters.size)||5)); } catch { size.value=filters.size||5; }
    account.value=filters.account||'';
    const type=root.querySelector('#personal-type');let appliedType=Array.isArray(filters.type)?filters.type:filters.type?[filters.type]:[];const applyType=values=>{for(const o of type.options)o.selected=values.includes(o.value);type.dispatchEvent(new Event('platform-choice-sync'));};applyType(appliedType);
    let store=filters.store||'';
    const workspaceKey=(root.dataset.workspaceAccount||'')+'|'+(root.dataset.workspaceStore||'');
    if(root.dataset.workspaceAccount){account.value=root.dataset.workspaceAccount;store=root.dataset.workspaceStore||'';}
    let legacyAccountScope=Array.isArray(filters.accounts)&&JSON.stringify(filters.accounts)!==JSON.stringify(account.value?[account.value]:[]);
    const accountFilter=root.querySelector('#personal-accounts'),selectedAccounts=new Set(account.value?[account.value]:[]);
    const allowedAccounts=new Map();root.querySelectorAll('[data-collaboration-account]:not([data-collaboration-store])').forEach(b=>{if(b.dataset.collaborationAccount)allowedAccounts.set(b.dataset.collaborationAccount,b.dataset.name||b.textContent.trim());});
    for(const [id,name] of allowedAccounts){const o=new Option(name,id);o.selected=selectedAccounts.has(id);accountFilter.append(o);}for(const id of selectedAccounts)if(!allowedAccounts.has(id))selectedAccounts.delete(id);
    const applyAccounts=values=>{for(const o of accountFilter.options)o.selected=values.includes(o.value);accountFilter.dispatchEvent(new Event('platform-choice-sync'));};
    const viewport=window.NextAiCollaborationBoardState.create(root,root.dataset.user,'personal');
    window.addEventListener('pagehide',()=>{
        const {focused,...anchor}=viewport.capture();
        sessionStorage.setItem(storage+'.anchor',JSON.stringify(anchor));
    });
    let page, busy = false, generation=0, dragged=null, pointerDrag=null,loadedPriorityStamp='';
    const reorderHighlights=new Map();let reorderHighlightTimer;
    const selectedAssignees=new Set(Array.isArray(filters.assignedUsers)?filters.assignedUsers:[]);
    const selectedParticipants=new Set(Array.isArray(filters.participantUsers)?filters.participantUsers:[]);
    let scope=filters.scope||'ASSIGNED';
    const extent = filters.extent || {};
    const expanded=filters.expanded||{};
    function save() {
        sessionStorage.setItem(storage, JSON.stringify({workspace:workspaceKey,account:account.value, search:search.value, size:size.value, extent, expanded, scope, store, type:appliedType,accounts:[...selectedAccounts],assignedUsers:[...selectedAssignees],participantUsers:[...selectedParticipants]}));
    }
    function element(tag, text, parent) {
        const node = document.createElement(tag);
        node.textContent = text;
        parent.append(node);
        return node;
    }
    function solvedDuration(created,activity) {
        const elapsed=Date.parse(activity)-Date.parse(created);
        if(!Number.isFinite(elapsed)||elapsed<0)return '';
        const minutes=Math.floor(elapsed/60000);
        if(minutes<1)return '<1m';
        if(minutes<60)return minutes+'m';
        const hours=Math.floor(minutes/60);
        if(hours<24)return hours+'h'+(minutes%60?' '+minutes%60+'m':'');
        return Math.floor(hours/24)+'d'+(hours%24?' '+hours%24+'h':'');
    }
    function requestedPriorityUser(){
        return ['ACTIVE','ASSIGNED'].includes(scope)&&selectedAssignees.size===1?[...selectedAssignees][0]:'';
    }
    function priorityRequestStamp(){return JSON.stringify([scope,requestedPriorityUser(),account.value,store,search.value]);}
    function rankedView(){return ['ACTIVE','ASSIGNED'].includes(scope);}
    function canReorderKey(key){
        return rankedView()&&loadedPriorityStamp===priorityRequestStamp()&&Boolean(page?.priority?.ready)&&
            (page.priority.editableKeys||[]).includes(key.type+key.id);
    }
    function render() {
        placeScopeToggle();
        presentPeopleFilters();
        const filterCount=appliedType.length+selectedAssignees.size+selectedParticipants.size;let badge=filterControl.querySelector(':scope>summary .table-filter-count');if(!badge){badge=document.createElement('span');badge.className='table-filter-count';filterControl.querySelector(':scope>summary').append(badge);}badge.textContent=String(filterCount);badge.hidden=!filterCount;filterControl.querySelector(':scope>summary').setAttribute('aria-label',filterCount?'Filters, '+filterCount+' applied':'Filters');
        let summary=root.querySelector('.personal-applied-filter-summary');if(!summary){summary=document.createElement('span');summary.className='personal-applied-filter-summary table-applied-filter-summary';filterControl.after(summary);}summary.textContent=[appliedType.length?[...type.options].filter(o=>appliedType.includes(o.value)).map(o=>o.textContent).join(', '):'',selectedAssignees.size?selectedAssignees.size+' assigned users':'',selectedParticipants.size?selectedParticipants.size+' participants':''].filter(Boolean).join(' · ');summary.hidden=!summary.textContent.trim();
        const focusedGroup=document.activeElement?.closest('.personal-group-toggle')?.dataset.groupKey;
        clearInsertion();
        root.dataset.loadedScope=scope;
        const columns = root.querySelector('#personal-columns');

        const filtered=filteredRows();
        const ranked=rankedView();
        status.textContent=page.priority?.notice||scopePeopleNotice||(legacyAccountScope?'Account scope follows the account/store selector.':'');status.classList.toggle('personal-empty-status',!filtered.length);legacyAccountScope=false;
        const count=Math.max(1,Math.min(50,Number(size.value)||5));

        const first=filtered.slice(0,count),firstIds=new Set(first.map(r=>r.card.key.type+r.card.key.id));
        const labels={THIS_WEEK:'This week',LAST_WEEK:'Last week',EARLIER_THIS_MONTH:'This month',LAST_MONTH:'Last month',OLDER:'Older'};
        const groups=[['',first]];
        for(const window of page.windows||[]){
            const rows=filtered.filter(r=>{
                const id=r.card.key.type+r.card.key.id,at=page.dates?.[id];
                return !firstIds.has(id)&&at&&(!window.from||Date.parse(at)>=Date.parse(window.from))&&Date.parse(at)<Date.parse(window.until);
            });
            if(rows.length)groups.push([labels[window.key]||window.key,rows]);
        }
        let wrap=columns.querySelector('.table-wrap');
        if(!wrap){wrap=element('div','',columns);wrap.className='table-wrap';}
        wrap.querySelectorAll('tbody').forEach(n=>n.remove());
        let table=wrap.querySelector('table');
        if(!table){table=element('table','',wrap);table.className='collaboration-table';}
        table.querySelector('thead [data-column="record-context"]')?.remove();
        delete table.dataset.tableWidgetReady; delete table.dataset.overviewReady;
        const preference=window.NextAiTablePreferences?.read('personal-collaboration');
        if(preference?.schema===2&&!preference.order.includes('attachments')&&preference.order.includes('subject')){const order=[...preference.order];order.splice(order.indexOf('subject'),0,'attachments');window.NextAiTablePreferences.write('personal-collaboration',{...preference,order});}
        table.dataset.tableWidget='personal-collaboration';table.dataset.priorityAfterRecord=String(ranked);table.dataset.dataToolsReady='true';
        const head=table.tHead?.rows[0]||element('tr','',element('thead','',table));
        if(!head.cells.length)
        for(const caption of ['Attachments','Subject','Conversation','People','Created','Last activity','Assigned to','Due date','Actions']){
            const th=element('th',caption==='Attachments'?'':caption,head);if(caption==='Attachments'){th.dataset.column='attachments';th.className='personal-resource-heading';th.setAttribute('aria-label','Links or attachments');const label=element('span','Attachments',th);label.className='visually-hidden';}if(caption==='Actions')th.dataset.contextActions='';
        }
        const oldPriority=head.querySelector('[data-column=priority]');
        if(ranked&&!oldPriority){
            const priority=element('th','Priority',head);priority.dataset.column='priority';priority.dataset.columnRequired='true';priority.dataset.noSort='true';
            head.prepend(priority);
        }else if(!ranked)oldPriority?.remove();
        const priorityHeading=head.querySelector('[data-column=priority]');if(priorityHeading)priorityHeading.textContent=page.priority?.delegated?'Priority · '+(page.priority.ownerName||filterPeople.get(page.priority.ownerId)?.name||'Selected person'):'My priority';
        if(filtered.length&&!head.querySelector('[data-context-actions]'))element('th','Actions',head).dataset.contextActions='';
        if(!filtered.length)head.querySelector('[data-context-actions]')?.remove();
        if(!filtered.length){
            const cell=element('td','',element('tr','',element('tbody','',table)));cell.colSpan=ranked?10:9;cell.className='personal-empty-cell';
            element('strong',scope==='ASSIGNED'?'No conversations assigned to you in this view':'No conversations match this view',cell);
            element('span','Try another account, or adjust your search and filters.',cell);
        }
        for(const [label,rows] of groups){
            const section=element('tbody','',table);
            const key=[scope,account.value,store,appliedType,search.value,label].join('|');
            if(label){
                const groupCell=element('td','',element('tr','',section));groupCell.colSpan=ranked?10:9;
                const heading=element('button',(rows.length?(expanded[key]?'▾ ':'▸ '):'')+label+' · '+rows.length,groupCell);
                heading.className='personal-group-toggle';heading.textContent=label+' · '+rows.length;const arrow=element('span','',heading);arrow.className='personal-group-chevron';arrow.setAttribute('aria-hidden','true');heading.title=(expanded[key]?'Collapse ':'Expand ')+label;heading.type='button';heading.dataset.groupKey=key;heading.setAttribute('aria-expanded',String(Boolean(expanded[key])));
                heading.disabled=!rows.length;
                heading.onclick=()=>{expanded[key]=!expanded[key];save();render();restoreGroup(key,true);};
                if(!expanded[key])continue;
            }
            const tbody=section;
            const olderExtra=Math.max(0,Math.floor((Number(extent[key])||0)/25))*25;
            const limit=label==='Older'?25+olderExtra:label?rows.length:count;
            for(const row of rows.slice(0,limit)) {
                const closed=['DONE','CLOSED'].includes(row.card.state);
                const c=row.card, article=element('tr','',tbody);
                article.id=c.key.type+c.key.id; article.dataset.cardId=article.id; article.className='collaboration-open-row'; article.tabIndex=0;

                if(ranked){
                    const priority=element('td','',article);priority.dataset.column='priority';priority.className='personal-priority-cell';
                    const editable=canReorderKey(c.key);
                    const grip=element('button','⠿',priority);grip.type='button';grip.className='personal-priority-handle';grip.draggable=false;
                    grip.dataset.focusKey='priority';grip.setAttribute('aria-label','Move priority for '+c.title);
                    grip.setAttribute('aria-keyshortcuts','Alt+ArrowUp Alt+ArrowDown');
                    element('span',row.position==null?'—':String(row.position),priority).dataset.priorityNumber='';
                    if(row.position!=null&&editable){
                        bindRowDrag(article,c.key);
                        grip.onkeydown=event=>{
                            if(!event.altKey||!['ArrowUp','ArrowDown'].includes(event.key))return;
                            event.preventDefault();const delta=event.key==='ArrowUp'?-1:1;
                            const eligible=filtered.filter(item=>canReorderKey(item.card.key)&&document.getElementById(item.card.key.type+item.card.key.id));
                            const target=eligible[eligible.indexOf(row)+delta];
                            if(target&&canReorderKey(target.card.key))reorder(c.key,target.card.key,delta<0?'BEFORE':'AFTER');
                        };
                    }else{grip.remove();priority.title=row.position==null?'No saved priority':'View only';}
                }
                const resource=element('td','',article);resource.className='personal-resource-cell';
                const indicators=page.indicatorsByCard?.[c.key.type+c.key.id];
                if(indicators&&(indicators.attachment||indicators.link)){const icon=element('span','',resource);icon.title=indicators.attachment&&indicators.link?'Links and attachments':indicators.attachment?'Attachments':'Links';icon.setAttribute('role','img');icon.setAttribute('aria-label',icon.title);icon.innerHTML='<svg viewBox="0 0 24 24" aria-hidden="true"><path d="m9 12 5.5-5.5a3 3 0 014.2 4.2l-7.4 7.4a5 5 0 01-7.1-7.1l7.1-7.1"/></svg>';}
                const detail=page.reviews?.[c.key.id];
                const subject=element('td','',article);subject.className='personal-subject-cell';
                const layout=element('div','',subject);layout.className='table-overview-layout';
                const accountChoice=[...root.querySelectorAll('[data-collaboration-account]:not([data-collaboration-store])')].find(b=>b.dataset.collaborationAccount===(c.contextAccount||c.account));
                const picture=page.pictures?.[c.key.id]||accountChoice?.dataset.logo;
                article.dataset.image=picture||'';article.dataset.title=detail?.subjectLabel||c.title;
                article.dataset.productPhoto=String(Boolean(page.pictures?.[c.key.id])&&!c.sourceRestricted&&(detail?.subjectType||c.subjectType)!=='PLATFORM');
                const rail=element('div','',layout);rail.className='table-overview-rail';
                const chatButton=element('button','',rail);chatButton.className='collaboration-row-button';chatButton.type='button';chatButton.dataset.conversationCount=String(detail?.messageCount||0);chatButton.dataset.assignedToMe=String(!closed&&(c.assignedToMe??(c.key.type==='REVIEW'&&(detail?.assigneeEmail||'').split(',').some(email=>email.trim().toLowerCase()===root.dataset.user.toLowerCase()))));chatButton.dataset.unreadMessageCount=String(detail?.unreadMessageCount||0);chatButton.setAttribute('aria-label','Open conversation');
                const chat=element('img','',chatButton);chat.src=window.NextAiIcons?.source(chatButton.dataset.assignedToMe==='true'?'collaboration-assigned-red':'collaboration-blue')||'/images/platform/optimized32/collaboration-default.png?v=20261109-icons32-1';chat.dataset.collaborationIcon='';chat.alt=chatButton.dataset.assignedToMe==='true'?'Assigned to you':'Conversation';chat.className='platform-icon';
                const copy=element('div','',layout);copy.className='collaboration-record-copy';
                const subjectOpen=element('button',subjectTitle(detail,c),copy);subjectOpen.type='button';subjectOpen.className='personal-subject-open';subjectOpen.dataset.focusKey='subject-open';
                element('small',c.context,copy);
                const heading=element('td','',article);heading.className='collaboration-topic';

                const open=element('button',(detail?.messageCount||0)+' messages',heading);open.title=c.title;open.type='button';open.className='collaboration-open-thread';open.dataset.focusKey='open';open.dataset.open='';
                open.onclick=()=>{
                    if(detail){
                        Object.assign(open.dataset,{reviewId:detail.id,subjectType:detail.subjectType,subjectKey:detail.subjectKey,
                            title:detail.subjectLabel||c.title,entityType:detail.subjectType,identifier:sourceContext(c,detail),status:detail.status,subjectLabel:detail.subjectLabel||c.title,parentUrl:detail.parentUrl||'',personalContext:detail.id,image:picture||'',
                            messageType:scope==='PRIVATE'?'PRIVATE_NOTE':'TEAM_CHAT',canCollaborate:String((page.editableAccounts||[]).includes(c.account))});
                        window.openCollaborationReview?.(open);
                    }else if(c.parent)openNativeTask(c,open);
                };

                subjectOpen.onclick=()=>open.click();

                const peopleCell=element('td','',article),loop=page.loopByCard?.[c.key.type+c.key.id];
                const people=element(loop?.editable?'button':'div','',peopleCell);people.className='collaboration-participants personal-people-trigger';
                if(loop?.editable){people.type='button';people.dataset.watchReview='';people.dataset.focusKey='people';people.dataset.reviewId=detail.id;people.dataset.accountId=c.account;people.setAttribute('aria-haspopup','dialog');people.setAttribute('aria-expanded','false');}
                personChips(people,loop?loop.people:(page.peopleByCard?.[c.key.type+c.key.id]||[]).filter(p=>p.participant),'People in the loop',loop?'':detail?.participants||'');
                const date=value=>value?new Date(value).toLocaleDateString():'—';
                element('time',date(detail?.createdAt),element('td','',article));
                const activity=scope==='CLOSED'?page.dates?.[c.key.type+c.key.id]:detail?.updatedAt;
                const activityCell=element('td','',article);
                const activityLine=element('div','',activityCell);activityLine.className='personal-last-activity';
                element('time',date(activity),activityLine);
                const solved=scope==='CLOSED'?solvedDuration(detail?.createdAt||c.createdAt,activity):'';
                if(solved){const duration=element('span',' · Solved in '+solved,activityLine);duration.className='personal-solved-duration';duration.title='Solved in '+solved;}

                const assignedCell=element('td','',article),dueCell=element('td','',article);
                if(detail){
                    const editable=(page.editableAccounts||[]).includes(c.account);
                    article.dataset.reviewId=detail.id;article.dataset.status=detail.status;article.dataset.dueAt=detail.dueAt||'';
                    const assignment=element('button','',assignedCell);assignment.type='button';assignment.className='assignment-trigger';assignment.disabled=!editable||detail.messageCount===detail.privateNoteCount;
                    personChips(assignment,(page.peopleByCard?.[c.key.type+c.key.id]||[]).filter(p=>p.assigned),'Assigned to',detail.assigneeName||'');assignment.dataset.focusKey='assignees';
                    Object.assign(assignment.dataset,{assignReview:'',reviewId:detail.id,accountId:c.account,assignedEmails:detail.assigneeEmail||'',
                        assignmentUrl:'/app/collaboration/personal/reviews/'+detail.id+'/assignees'});
                    const due=element('button','',dueCell);due.type='button';due.className='task-due-button';due.disabled=closed||!editable;
                    Object.assign(due.dataset,{editDue:'',reviewId:detail.id,dueDate:detail.dueDate||'',timeZone:detail.dueTimeZone||'America/Los_Angeles',
                        dueUrl:'/app/collaboration/personal/reviews/'+detail.id+'/due-date'});
                    due.insertAdjacentHTML('afterbegin','<svg viewBox="0 0 24 24" aria-hidden="true"><rect x="4" y="5" width="16" height="16" rx="3"/><path d="M8 3v4M16 3v4M4 11h16"/></svg>');
                    element('span',detail.dueDate?detail.dueDate.slice(5,7)+'/'+detail.dueDate.slice(8,10)+'/'+detail.dueDate.slice(2,4):'No due date',due);
                }else{
                    element('span','—',assignedCell);element('span','No due date',dueCell);
                }
                const actionCell=element('td','',article);
                const actions=element('div','',actionCell);actions.dataset.contextMenu='';actions.dataset.title=c.title;
                chatButton.onclick=()=>open.click();
                if(c.key.type==='REVIEW'&&(page.deletableReviews||[]).includes(c.key.id)){
                    const remove=element('button','Delete task',actions);remove.type='button';remove.dataset.actionIcon='action:trash';remove.dataset.actionDescription='Delete this task';
                    remove.onclick=async()=>{
                        if(busy||!window.NextAiConfirm)return;busy=true;
                        try{
                            const accepted=await window.NextAiConfirm({title:'Delete task?',message:'Delete this conversation and your messages? This cannot be undone. Tasks with another person’s contribution cannot be deleted.',accept:'Delete',danger:true});
                            if(!accepted)return;remove.disabled=true;
                            const body=new FormData(document.querySelector('#personal-form'));
                            const response=await fetch('/app/collaboration/personal/reviews/'+encodeURIComponent(c.key.id)+'/delete',{method:'POST',body,headers:{Accept:'application/json'}});
                            if(!response.ok){const result=await response.json().catch(()=>({}));throw Error(result.error||'The task could not be deleted. It may have new contributions.');}
                            try{await load();status.textContent='Task deleted.';}catch{status.textContent='Task deleted. The list could not refresh; refresh the page to update it.';}
                        }catch(error){status.textContent=error.message;}
                        finally{busy=false;remove.disabled=false;if(refreshQueued)refreshVisibleQueue();}
                    };
                }
                const action=element('button',closed?'Reopen task':'Close task',actions);
                action.dataset.actionIcon=closed?'action:undo':'action:conversationDone';action.dataset.actionDescription=closed?'Reopen this task':'Close this task';
                action.onclick=async()=>{
                    if(busy) return;
                    if(closed&&!window.NextAiConfirm)return;
                    const accepted=!closed||await window.NextAiConfirm({title:'Reopen conversation?',
                        message:'Update this conversation’s status. Notifications follow the existing account settings.',accept:'Reopen'});
                    if(!accepted){const trigger=article.querySelector('.table-action-trigger');(trigger||article).focus({preventScroll:true});return;}
                    let closure=null;if(!closed){try{closure=await window.NextAiCloseTask(c.key.type==='REVIEW'?'/app/collaboration/personal/context/'+c.key.id+'/reviews/'+c.key.id+'/close-reasons':null);}catch{status.textContent='Close reasons could not be loaded.';return;}if(!closure)return;}
                    busy=true;
                    try {
                        const body=new URLSearchParams(new FormData(document.querySelector('#personal-form')));
                        body.set('id',c.key.id);body.set('type',c.key.type);body.set('close',String(!closed));if(closure){body.set('closeReason',closure.reason);body.set('closeNote',closure.notes);}
                        const response=await fetch('/app/collaboration/personal/state',{method:'POST',body});
                        if(!response.ok) throw Error();
                        await load();document.getElementById(article.id)?.focus();
                    } catch {status.textContent='The status could not be changed. Check access and refresh.';}
                    finally {busy=false;if(refreshQueued)refreshVisibleQueue();}
                };
            }
            if(label==='Older'&&rows.length>limit){
                const moreCell=element('td','',element('tr','',section));moreCell.colSpan=ranked?10:9;
                const more=element('button','Load more',moreCell);more.type='button';more.className='secondary-button';more.onclick=async()=>{
                more.disabled=true;more.textContent='Loading conversations…';const before=new Set([...table.querySelectorAll('tr[data-card-id]')].map(n=>n.dataset.cardId));await new Promise(resolve=>requestAnimationFrame(resolve));extent[key]=olderExtra+25; save();render();const next=[...table.querySelectorAll('tr[data-card-id]')].find(n=>!before.has(n.dataset.cardId));next?.scrollIntoView({block:'nearest'});
            };
            }
        }
        if(filtered.length){
            const noun=ranked?'assigned conversation':scope==='CLOSED'?'closed conversation':scope==='PRIVATE'?'private note':'active conversation';
            const accountName=selectedAccounts.size?[...selectedAccounts].map(id=>allowedAccounts.get(id)||'Selected account').join(', '):'all accessible accounts';
            status.textContent=filtered.length+' '+noun+(filtered.length===1?'':'s')+' across '+accountName+' · Showing '+table.querySelectorAll('tr[data-card-id]').length;
        }
        window.NextAiTableWidget?.refresh();
        paintReorderHighlights();
        if(focusedGroup&&document.activeElement===document.body)restoreGroup(focusedGroup,false);
    }
    function subjectTitle(detail,card){
        return detail?.title&&detail.title!=='Conversation about '+detail.subjectLabel?detail.title:(detail?.subjectLabel||card.title);
    }
    let savedTimer;
    size.onchange=()=>{
        size.value=Math.max(1,Math.min(50,Number(size.value)||5));
        const feedback=root.querySelector('#personal-size-saved');
        try{localStorage.setItem(storage+'.initialRows',size.value);feedback.textContent='Saved';}
        catch{feedback.textContent='For this visit';}
        save();render();clearTimeout(savedTimer);savedTimer=setTimeout(()=>feedback.textContent='',2500);
    };
    function sourceContext(card,detail){
        const sourceStore=card.store||detail.storeId;
        const option=[...root.querySelectorAll('[data-collaboration-store]')].find(b=>b.dataset.collaborationAccount===card.account&&b.dataset.collaborationStore===sourceStore);
        const name=option?.dataset.name;
        return name&&name!==card.context?card.context+' · '+name:card.context;
    }
    async function openNativeTask(card,trigger){
        const dialog=element('dialog','',document.body);dialog.className='invite-dialog';
        const shell=element('section','',dialog);shell.className='dialog-shell';
        const header=element('header','',shell);header.className='dialog-header';element('h2',card.title,header);
        const close=element('button','×',header);close.className='dialog-close';close.type='button';close.setAttribute('aria-label','Close task');close.onclick=()=>dialog.close();
        const body=element('div','',shell);body.className='dialog-body';if(card.sourceRestricted){const notice=element('p','Source access required. Ask an account administrator for access to the original record.',body);notice.className='notice';}
        const error=element('p','Loading task…',body);error.setAttribute('role','status');
        const list=element('div','',body),more=element('button','Load earlier messages',body);more.type='button';more.className='secondary-button';more.hidden=true;
        let oldest;
        async function messages(append=false){
            const params=new URLSearchParams({parent:card.parent});if(append&&oldest){params.set('before',oldest.createdAt);params.set('beforeId',oldest.id);}
            const response=await fetch('/app/collaboration/board/tasks/'+card.key.id+'/messages?'+params,{cache:'no-store'});if(!response.ok)throw Error('This task could not be loaded.');
            const notes=await response.json();if(!append)list.replaceChildren();
            for(const note of notes){const article=element('article','',list);element('strong',note.author,article);element('small',new Date(note.createdAt).toLocaleString(),article);element('p',note.body,article);
                for(const file of note.files||[]){const link=element('a',file.name,article);link.href='/app/collaboration/board/tasks/'+card.key.id+'/files/'+file.id+'?parent='+encodeURIComponent(card.parent);}}
            oldest=notes.at(-1);more.hidden=notes.length<50;error.textContent=notes.length?'':'No messages yet.';
        }
        more.onclick=()=>messages(true).catch(e=>error.textContent=e.message);
        const form=document.querySelector('#personal-form').cloneNode(true);form.removeAttribute('id');form.hidden=false;body.append(form);
        const field=element('textarea','',form);field.name='body';field.maxLength=4000;field.required=true;field.setAttribute('aria-label','Reply to task');field.placeholder='Write a message…';
        const send=element('button','Send',form);send.type='submit';send.className='primary-button';
        form.onsubmit=async event=>{event.preventDefault();send.disabled=true;try{const data=new FormData(form);data.set('parent',card.parent);
            const response=await fetch('/app/collaboration/board/tasks/'+card.key.id+'/messages',{method:'POST',body:data});if(!response.ok)throw Error('Your reply could not be saved.');field.value='';await messages();
        }catch(e){error.textContent=e.message;}finally{send.disabled=false;}};
        dialog.addEventListener('close',()=>{dialog.remove();trigger.focus({preventScroll:true});window.dispatchEvent(new Event('personal-collaboration-updated'));});
        dialog.showModal();messages().catch(e=>error.textContent=e.message);
    }
    function visiblePriorityKeys(){
        return [...root.querySelectorAll('tr[data-card-id]')].map(row=>page.rows.find(item=>item.card.key.type+item.card.key.id===row.dataset.cardId))
            .filter(row=>row&&canReorderKey(row.card.key)).sort((a,b)=>a.position-b.position).map(row=>row.card.key);
    }
    function changesOrder(from,target,after){
        if(!canReorderKey(from)||!canReorderKey(target))return false;
        const ranks=page.priority?.delegated?(pointerDrag?.priorityRanks||new Map(visiblePriorityKeys().map((key,i)=>[key.type+key.id,i+1]))):null;
        const rank=key=>ranks?(ranks.get(key.type+key.id)||null):page.rows.find(r=>sameKey(r.card.key,key))?.position;
        const a=rank(from),b=rank(target);if(a==null||b==null||a===b)return false;
        const next=after?(a<b?b:b+1):(a<b?b-1:b);
        return next!==a;
    }
    function sameKey(a,b){return a?.type===b?.type&&a?.id===b?.id;}
    function bindRowDrag(article,key){
        // Arbitrate click versus drag ourselves: native button/image dragging is inconsistent.
        article.draggable=false;article.addEventListener('dragstart',event=>event.preventDefault());
        article.addEventListener('pointerdown',event=>{
            if(busy||!canReorderKey(key)||pointerDrag||event.button!==0||event.isPrimary===false||event.pointerType==='touch')return;
            const control=event.target.closest('a,button,input,select,textarea,summary,[contenteditable],[role=button],[role=checkbox]');
            if(control&&!control.matches('.personal-subject-open,.personal-priority-handle'))return;
            if(event.target.closest('[popover],dialog,details[open]'))return;
            pointerDrag={article,key,id:event.pointerId,x:event.clientX,y:event.clientY,moved:false,target:null,priorityRanks:page.priority?.delegated?new Map(visiblePriorityKeys().map((key,i)=>[key.type+key.id,i+1])):null};
        },true);
    }
    function createDragPreview(gesture){
        const source=gesture.article,rect=source.getBoundingClientRect(),copy=source.cloneNode(true);
        const originals=[source,...source.querySelectorAll('*')],copies=[copy,...copy.querySelectorAll('*')];
        const styles=['display','box-sizing','position','top','right','bottom','left','width','height','min-width','max-width','min-height','max-height','padding','margin','color','background-color','background-image','background-size','background-position','background-repeat','font-family','font-size','font-weight','font-style','line-height','letter-spacing','text-align','text-transform','white-space','vertical-align','border','border-radius','box-shadow','gap','flex','flex-direction','align-items','justify-content','overflow','object-fit','opacity'];
        originals.forEach((original,index)=>{
            const node=copies[index],computed=getComputedStyle(original);
            for(const attribute of [...node.attributes])if(!['src','srcset','alt','viewBox','d','fill','stroke','width','height'].includes(attribute.name))node.removeAttribute(attribute.name);
            for(const name of styles)node.style.setProperty(name,computed.getPropertyValue(name));
            node.style.animation='none';node.style.transition='none';
            if(['sticky','fixed'].includes(computed.position)){node.style.position='static';node.style.top='auto';node.style.left='auto';}
            if(original.tagName==='TD'){node.style.width=original.getBoundingClientRect().width+'px';node.style.boxSizing='border-box';}
            if(node.matches('button,input,select,textarea'))node.disabled=true;
            if(node.matches('script,iframe,object,embed,style,link'))node.remove();
        });
        copy.style.opacity='1';copy.style.height=rect.height+'px';
        const table=document.createElement('table');table.style.cssText='border-collapse:collapse;table-layout:fixed;margin:0;';table.style.width=rect.width+'px';
        const body=document.createElement('tbody');body.append(copy);table.append(body);dragPreviewContent.replaceChildren(table);
        gesture.previewOffsetX=gesture.x-rect.left;gesture.previewOffsetY=gesture.y-rect.top;dragPreview.hidden=false;
    }
    function positionDragPreview(gesture){dragPreview.style.transform='translate('+(gesture.xNow-gesture.previewOffsetX)+'px,'+(gesture.yNow-gesture.previewOffsetY)+'px)';}
    function locatePointerDrop(event){
        clearInsertion();if(!pointerDrag?.moved)return;
        const article=document.elementFromPoint(event.clientX,event.clientY)?.closest('tr[data-card-id]');
        pointerDrag.target=null;
        if(!article||!root.contains(article)||article===pointerDrag.article)return;
        const key=page.rows.find(row=>row.card.key.type+row.card.key.id===article.dataset.cardId)?.card.key;
        if(!key)return;const rect=article.getBoundingClientRect(),after=event.clientY>rect.top+rect.height/2;
        if(!changesOrder(pointerDrag.key,key,after))return;
        pointerDrag.target={key,after};article.classList.add(after?'personal-drop-after':'personal-drop-before');
    }
    function scrollPointerDrag(){
        const gesture=pointerDrag;if(!gesture?.moved)return;gesture.frame=0;
        let host=gesture.article.parentElement;
        while(host&&!(host.scrollHeight>host.clientHeight&&/auto|scroll/.test(getComputedStyle(host).overflowY)))host=host.parentElement;
        host=host||document.scrollingElement;if(!host)return;
        const rect=host===document.scrollingElement?{top:0,bottom:innerHeight}:host.getBoundingClientRect();
        const step=gesture.yNow<rect.top+28?-10:gesture.yNow>rect.bottom-28?10:0;
        if(!step)return;const before=host.scrollTop;host.scrollTop+=step;
        if(host.scrollTop!==before){locatePointerDrop({clientX:gesture.xNow,clientY:gesture.yNow});gesture.frame=requestAnimationFrame(scrollPointerDrag);}
    }
    document.addEventListener('pointermove',event=>{
        const gesture=pointerDrag;if(!gesture||event.pointerId!==gesture.id)return;
        if(!gesture.moved){
            if(Math.hypot(event.clientX-gesture.x,event.clientY-gesture.y)<6)return;
            gesture.moved=true;dragged=gesture.key;createDragPreview(gesture);gesture.article.setPointerCapture?.(gesture.id);
            gesture.article.classList.add('personal-dragging');root.classList.add('personal-row-moving');window.getSelection()?.removeAllRanges();
        }
        event.preventDefault();gesture.xNow=event.clientX;gesture.yNow=event.clientY;positionDragPreview(gesture);locatePointerDrop(event);if(!gesture.frame)scrollPointerDrag();
    },{passive:false});
    function finishPointerDrag(event,cancelled=false){
        const gesture=pointerDrag;if(!gesture||event.pointerId!==gesture.id)return;
        if(gesture.moved&&!cancelled)locatePointerDrop(event);
        const target=gesture.target;dragPreview.hidden=true;dragPreviewContent.replaceChildren();if(gesture.frame)cancelAnimationFrame(gesture.frame);pointerDrag=null;dragged=null;clearInsertion();
        gesture.article.classList.remove('personal-dragging');root.classList.remove('personal-row-moving');
        if(gesture.article.hasPointerCapture?.(gesture.id))gesture.article.releasePointerCapture(gesture.id);
        if(gesture.moved){
            // Consume this gesture's synthetic click only; the next ordinary click works normally.
            const suppress=click=>{click.preventDefault();click.stopImmediatePropagation();};
            document.addEventListener('click',suppress,{capture:true,once:true});setTimeout(()=>document.removeEventListener('click',suppress,true),0);
            event.preventDefault();
            if(!cancelled&&target)reorder(gesture.key,target.key,target.after?'AFTER':'BEFORE');
        }
        if(refreshQueued&&!busy)setTimeout(refreshVisibleQueue,0);
    }
    document.addEventListener('pointerup',event=>finishPointerDrag(event));
    document.addEventListener('pointercancel',event=>finishPointerDrag(event,true));
    document.addEventListener('lostpointercapture',event=>finishPointerDrag(event,true));
    document.addEventListener('keydown',event=>{if(event.key==='Escape'&&pointerDrag){event.preventDefault();finishPointerDrag({pointerId:pointerDrag.id,preventDefault(){}},true);}});
    window.addEventListener('blur',()=>{if(pointerDrag)finishPointerDrag({pointerId:pointerDrag.id,preventDefault(){}},true);});
    function clearInsertion(){root.querySelectorAll('.personal-drop-before,.personal-drop-after').forEach(r=>r.classList.remove('personal-drop-before','personal-drop-after'));}
    function paintReorderHighlights(){
        const now=Date.now();
        root.querySelectorAll('tr[data-card-id]').forEach(row=>{
            const expiry=reorderHighlights.get(row.dataset.cardId),remaining=(expiry||0)-now;
            if(remaining>0){
                if(!row.classList.contains('personal-priority-saved')){
                    for(const cell of row.cells)cell.style.setProperty('--priority-original-background',getComputedStyle(cell).backgroundColor);
                    row.style.setProperty('--priority-highlight-duration',remaining+'ms');row.classList.add('personal-priority-saved');
                }
            }else{row.classList.remove('personal-priority-saved');row.style.removeProperty('--priority-highlight-duration');for(const cell of row.cells)cell.style.removeProperty('--priority-original-background');}
        });
        for(const [id,expiry] of reorderHighlights)if(expiry<=now)reorderHighlights.delete(id);
    }
    function scheduleReorderHighlightCleanup(){
        clearTimeout(reorderHighlightTimer);if(!reorderHighlights.size)return;
        const remaining=Math.max(1,Math.min(...reorderHighlights.values())-Date.now());
        reorderHighlightTimer=setTimeout(()=>{paintReorderHighlights();scheduleReorderHighlightCleanup();},remaining);
    }
    function confirmReorderHighlight(from,target){
        const expiry=Date.now()+1000;
        for(const key of [from,target]){const id=key.type+key.id;reorderHighlights.set(id,expiry);
            const row=document.getElementById(id);if(row?.classList.contains('personal-priority-saved')){row.classList.remove('personal-priority-saved');if(row.cells[0])getComputedStyle(row.cells[0]).animationName;}
        }
        paintReorderHighlights();scheduleReorderHighlightCleanup();
    }
    async function reorder(from,target,placement){
        if(busy||!canReorderKey(from)||!canReorderKey(target))return;
        busy=true;let acknowledged=false;
        try{
            const data=new URLSearchParams(new FormData(document.querySelector('#personal-form')));
            Object.entries({type:from.type,id:from.id,targetType:target.type,target:target.id,revision:page.revision,placement,scope}).forEach(([k,v])=>data.set(k,v));
            const owner=requestedPriorityUser();if(owner)data.set('priorityUser',owner);if(page.priority?.token)data.set('priorityToken',page.priority.token);
            if(account.value)data.set('priorityAccount',account.value);if(store)data.set('priorityStore',store);
            if(page.priority?.delegated){for(const key of visiblePriorityKeys())if(key.type==='REVIEW')data.append('priorityReviews',key.id);}
            const response=await fetch('/app/collaboration/personal/position',{method:'POST',body:data});
            if(!response.ok){
                await load();
                status.textContent=response.status===409?'Your order changed. Review the refreshed priorities and try again.':'Your priority could not be saved.';
                return;
            }
            acknowledged=true;const refreshed=await load();
            if(refreshed===false){status.textContent='Priority saved. The current list is refreshing.';return;}
            revealPriority(from);revealPriority(target);confirmReorderHighlight(from,target);
            const row=document.getElementById(from.type+from.id),grip=row?.querySelector('[data-focus-key=priority]');
            if(grip){grip.focus({preventScroll:true});grip.scrollIntoView({block:'nearest'});}
            status.textContent='Priority saved.';
        }catch{
            try{await load();}catch{}
            status.textContent=acknowledged?'Priority saved; the list could not refresh. Refresh to see the saved order.':'The saved order could not be confirmed. Refresh and try again.';
        }finally{busy=false;dragged=null;clearInsertion();if(refreshQueued)refreshVisibleQueue();}
    }
    function revealPriority(key){
        const filtered=filteredRows(),index=filtered.findIndex(r=>sameKey(r.card.key,key));
        const count=Number(size.value)||5;
        if(index<0||index<count)return;
        const id=key.type+key.id,at=page.dates?.[id];
        const window=page.windows?.find(w=>at&&(!w.from||Date.parse(at)>=Date.parse(w.from))&&Date.parse(at)<Date.parse(w.until));
        if(!window)return;
        const labels={THIS_WEEK:'This week',LAST_WEEK:'Last week',EARLIER_THIS_MONTH:'This month',LAST_MONTH:'Last month',OLDER:'Older'};
        const group=filtered.slice(count).filter(r=>{const date=page.dates?.[r.card.key.type+r.card.key.id];return date&&(!window.from||Date.parse(date)>=Date.parse(window.from))&&Date.parse(date)<Date.parse(window.until);});
        const groupIndex=group.findIndex(r=>sameKey(r.card.key,key));
        const groupKey=[scope,account.value,store,appliedType,search.value,labels[window.key]||window.key].join('|');
        expanded[groupKey]=true;extent[groupKey]=Math.max(extent[groupKey]||0,Math.ceil((groupIndex+1)/count)*count-count);
        save();render();
    }
    let returnScope=null;
    const scopeToggle=root.querySelector('.personal-scope-toggle');
    function placeScopeToggle(){
        const selected=root.querySelector('[data-personal-scope="'+scope+'"]');
        root.querySelectorAll('.personal-scope-paired').forEach(tab=>{if(tab!==selected)tab.classList.remove('personal-scope-paired');});
        if(scopeToggle&&selected){if(!selected.classList.contains('personal-scope-paired'))selected.classList.add('personal-scope-paired');if(scopeToggle.nextElementSibling!==selected)selected.before(scopeToggle);}
    }
    function scopeIdentity(button){
        if(!button)return;
        const all=!account.value,summary=root.querySelector('.context-switcher');
        root.querySelector('#collaboration-scope-label').textContent=button.dataset.name;
        if(account.value)returnScope=button;
        if(scopeToggle){
            const pressed=Boolean(account.value),name=pressed?(allowedAccounts.get(account.value)||'Account')+' · '+(store?button.dataset.name:'All stores'):'All accessible accounts';
            const destination=returnScope?(allowedAccounts.get(returnScope.dataset.collaborationAccount)||'Account')+' · '+(returnScope.dataset.collaborationStore?returnScope.dataset.name:'All stores'):'';
            scopeToggle.hidden=allowedAccounts.size<2||!returnScope;
            scopeToggle.setAttribute('aria-pressed',String(pressed));
            scopeToggle.title=name+' — '+(pressed?'Show all accessible accounts':'Return to '+destination);
            scopeToggle.setAttribute('aria-label',scopeToggle.title);
            const picture=scopeToggle.querySelector('img'),initials=scopeToggle.querySelector('.personal-scope-initials');
            picture.hidden=pressed&&!button.dataset.logo;initials.hidden=!picture.hidden;
            initials.textContent=button.dataset.initials||(allowedAccounts.get(account.value)||'Account').split(/\s+/).map(p=>p[0]).slice(0,2).join('');
            picture.onerror=()=>{picture.hidden=true;initials.hidden=false;};
            if(!picture.hidden)picture.src=pressed?button.dataset.logo:'/images/next-ai-mark-transparent.png';else picture.removeAttribute('src');
        }
        root.querySelector('#collaboration-scope-caption').textContent=store?[button.dataset.countryFlag,button.dataset.marketplaceLabel].filter(Boolean).join(' '):all?'All accessible accounts':'All stores · Account overview';
        const logo=summary?.querySelector('.context-brand-logo'),fallback=summary?.querySelector('[data-collaboration-scope-initials]');
        if(logo){logo.hidden=!all&&!button.dataset.logo;if(all||button.dataset.logo)logo.src=all?'/images/next-ai-mark-transparent.png':button.dataset.logo;else logo.removeAttribute('src');}
        if(fallback){fallback.hidden=all||Boolean(button.dataset.logo);fallback.textContent=button.dataset.initials||'';}
        const channel=summary?.querySelector('[data-collaboration-channel]');
        if(channel){
            const images={AMAZON:'/images/channels/amazon-seller.png',SHOPIFY:'/images/channels/shopify-bag.png',WALMART:'/images/channels/walmart-official.png'};
            channel.hidden=!store||!images[button.dataset.channel];
            channel.classList.toggle('walmart-channel',button.dataset.channel==='WALMART');
            channel.classList.toggle('amazon-channel',button.dataset.channel==='AMAZON');
            channel.classList.toggle('shopify-channel',button.dataset.channel==='SHOPIFY');
            const img=channel.querySelector('img');if(!channel.hidden){img.src=images[button.dataset.channel];img.alt=button.dataset.channel;}
        }
        root.querySelectorAll('[data-collaboration-account]').forEach(b=>b.classList.toggle('selected',b===button));
    }
    function personChips(parent,people,label,fallback=''){
        parent.replaceChildren();const values=people?.length?people:fallback.split(',').map(name=>({displayName:name.trim()})).filter(p=>p.displayName);
        const stack=element('span','',parent);stack.className='personal-person-chips';
        for(const person of values.slice(0,3)){
            const name=person.displayName||person.name||'Team member',chip=element('span',name.split(/\s+/).map(p=>p[0]).slice(0,2).join('').toUpperCase(),stack);
            chip.className='personal-person-chip';chip.title=name;chip.setAttribute('role','img');chip.setAttribute('aria-label',name);
            if(person.photoUrl){const img=document.createElement('img');img.src=person.photoUrl;img.alt='';img.onload=()=>chip.replaceChildren(img);}
        }
        if(values.length>3){const more=element('span','+'+(values.length-3),stack);more.className='personal-person-chip';more.title=values.slice(3).map(p=>p.displayName||p.name).join(', ');}
        if(!values.length)element('span','—',stack);
        parent.setAttribute('aria-label',label+': '+(values.map(p=>p.displayName||p.name).join(', ')||'None'));
        if(parent.tagName==='BUTTON'){const arrow=element('span','⌄',parent);arrow.setAttribute('aria-hidden','true');arrow.className='personal-people-chevron';}
    }
    function updateLoopMembers(event){
        const change=event.detail;if(!page||!change?.reviewId)return;const row=page.rows.find(r=>r.card.key.type==='REVIEW'&&r.card.key.id===change.reviewId);if(!row)return;
        const key='REVIEW'+change.reviewId,previous=page.loopByCard?.[key];if(!previous)return;
        page.loopByCard[key]={...previous,people:change.people,revision:change.revision,managed:change.managed};
        const merged=new Map((page.peopleByCard?.[key]||[]).filter(p=>p.assigned).map(p=>[p.id,{...p,participant:false}]));
        for(const person of change.people)merged.set(person.id,{...person,assigned:merged.has(person.id),participant:true});page.peopleByCard[key]=[...merged.values()];
        const button=[...root.querySelectorAll('[data-watch-review]')].find(n=>n.dataset.reviewId===change.reviewId);if(button)personChips(button,change.people,'People in the loop');
        if(filterControl.open)presentPeopleFilters();
    }
    function updateAssignedMembers(event){
        const {review,selectedPeople}=event.detail||{};if(!page||!review)return;const row=page.rows.find(r=>r.card.key.type==='REVIEW'&&r.card.key.id===review.id);if(!row)return;
        page.reviews[review.id]=review;const key='REVIEW'+review.id,selected=new Set(selectedPeople.map(p=>p.id)),merged=new Map((page.peopleByCard?.[key]||[]).map(p=>[p.id,{...p,assigned:selected.has(p.id)}]));
        for(const person of selectedPeople)merged.set(person.id,{...merged.get(person.id),...person,assigned:true,participant:merged.get(person.id)?.participant||false});page.peopleByCard[key]=[...merged.values()];
        row.card.assignedToMe=(review.assigneeEmail||'').split(',').some(email=>email.trim().toLowerCase()===root.dataset.user.toLowerCase());
        const button=[...root.querySelectorAll('[data-assign-review]')].find(n=>n.dataset.reviewId===review.id);if(button){button.dataset.assignedEmails=review.assigneeEmail||'';personChips(button,selectedPeople,'Assigned to');}
        const tr=document.getElementById(key),badge=tr?.querySelector('.collaboration-row-button');if(badge){badge.dataset.conversationCount=String(review.messageCount);badge.dataset.assignedToMe=String(row.card.assignedToMe&&review.status==='ACTIVE');window.prepareRecordCollaboration?.(badge);}
        const messages=tr?.querySelector('.collaboration-open-thread');if(messages)messages.textContent=review.messageCount+' messages';
        if(filterControl.open)presentPeopleFilters();
    }
    window.addEventListener('collaboration-loop-updated',updateLoopMembers);
    window.addEventListener('collaboration-assignment-updated',updateAssignedMembers);
    function initials(parent,value,label,focusable){
        const names=value.split(',').map(n=>n.trim()).filter(Boolean);
        const stack=element('span','',parent);stack.className='participant-stack';
        names.slice(0,3).forEach(name=>element('i',name[0],stack));
        if(names.length>3)element('i','+'+(names.length-3),stack);
        if(!names.length)element('span','—',stack);
        const full=names.length?names.join(', '):'Unassigned';
        if(focusable){stack.tabIndex=0;stack.setAttribute('role','img');stack.setAttribute('aria-label',label+': '+full);stack.title=full;}
        else {parent.setAttribute('aria-label',label+': '+full);parent.title=full;}
    }
    function restoreGroup(key,scroll){
        const button=[...root.querySelectorAll('.personal-group-toggle')].find(b=>b.dataset.groupKey===key);
        if(!button)return;
        button.focus({preventScroll:true});
        if(scroll){
            const sticky=[...root.querySelectorAll('thead,thead th,.table-standard-toolbar')].filter(n=>['sticky','fixed'].includes(getComputedStyle(n).position));
            const offset=Math.max(0,...sticky.map(n=>n.getBoundingClientRect().height))+12;
            button.style.scrollMarginTop=offset+'px';
            button.scrollIntoView({block:'start',behavior:'auto'});
        }
    }
    async function load(background=false) {
        const current=++generation,stamp=priorityRequestStamp();
        const res=await fetch('/app/collaboration/personal/data?'+new URLSearchParams({q:search.value,scope,...(requestedPriorityUser()?{priorityUser:requestedPriorityUser()}:{}),...(account.value?{priorityAccount:account.value}:{}),...(store?{priorityStore:store}:{})}));
        if(!res.ok) throw Error();
        const result=await res.json();if(current!==generation||stamp!==priorityRequestStamp())return false;
        if(background&&(busy||dragged||pointerDrag||document.hidden||document.querySelector('dialog[open],#collaboration-assignment-choices:popover-open'))){refreshQueued=true;return false;}
        page=result;loadedPriorityStamp=stamp;
        render();
    }
    const filterControl=type.closest('.table-filter-control'), filterPanel=type.closest('.table-filter-panel');
    let draftPeople={type:appliedType};
    const filterDraft=window.NextAiFilterDrafts.create({
        readApplied:()=>({type:appliedType}),
        emptyState:()=>({type:[]}),
        renderDraft:value=>{draftPeople=value;applyType(value.type);},
        commit:value=>{appliedType=value.type;save();render();return true;}
    });
    filterDraft.mountFooter(filterPanel,{close:()=>{filterControl.open=false;}});
    filterControl.addEventListener('toggle',()=>{if(filterControl.open)filterDraft.open();else filterDraft.discard();});
    type.onchange=()=>{draftPeople.type=[...type.selectedOptions].map(o=>o.value);filterDraft.update(draftPeople);};
    async function changeScope(button,opener){
        if(busy||pointerDrag||!button||!root.contains(button))return;
            account.value=button.dataset.collaborationAccount;selectedAccounts.clear();if(account.value)selectedAccounts.add(account.value);store=button.dataset.collaborationStore||'';
            const picker=button.closest('details');if(picker)picker.open=false;
            scopeIdentity(button);
            root.dataset.filterAccount=account.value;root.dataset.filterStore=store;save();(opener||picker?.querySelector('summary'))?.focus();
            const ticket=++peopleFilterRequest,stamp=peopleScopeStamp(),columns=root.querySelector('#personal-columns');columns.hidden=true;status.textContent='Loading conversations…';
            try{
                if(selectedAssignees.size||selectedParticipants.size){const choices=await readFilterPeople();if(ticket!==peopleFilterRequest||stamp!==peopleScopeStamp())return;const available=new Set(choices.map(p=>p.id));let changed=false;for(const selection of [selectedAssignees,selectedParticipants])for(const id of selection)if(choices.directoryComplete&&!available.has(id)){selection.delete(id);changed=true;}if(changed)scopePeopleNotice='People filters updated for this scope.';}
                if(ticket!==peopleFilterRequest)return;save();await load();if(ticket===peopleFilterRequest)columns.hidden=false;
            }catch{if(ticket===peopleFilterRequest)status.textContent='This scope could not be loaded. Please refresh or choose another scope.';}
    }
    root.querySelectorAll('[data-collaboration-account]').forEach(button=>{
        button.onclick=event=>{event.preventDefault();changeScope(button);};
    });
    if(scopeToggle)scopeToggle.onclick=()=>{
        const next=account.value?root.querySelector('[data-collaboration-account=""]'):returnScope;
        changeScope(next,scopeToggle);
    };
    const selectedScope=[...root.querySelectorAll('[data-collaboration-account]')].find(b=>b.dataset.collaborationAccount===account.value&&(b.dataset.collaborationStore||'')===store);
    if(selectedScope)scopeIdentity(selectedScope);
    else {account.value='';store='';scopeIdentity(root.querySelector('[data-collaboration-account=""]'));}
    root.dataset.filterAccount=account.value;root.dataset.filterStore=store;
    const scopePicker=root.querySelector('.context-menu');
    scopePicker?.addEventListener('keydown',event=>{
        if(event.key==='Escape'){event.preventDefault();scopePicker.open=false;scopePicker.querySelector('summary').focus();}
    });
    document.addEventListener('pointerdown',event=>{if(scopePicker?.open&&!scopePicker.contains(event.target))scopePicker.open=false;});
    function matchesPeople(card){
        const people=page.peopleByCard?.[card.key.type+card.key.id]||[];
        return (!selectedAssignees.size||people.some(p=>p.assigned&&selectedAssignees.has(p.id)))&&
            (!selectedParticipants.size||people.some(p=>p.participant&&selectedParticipants.has(p.id)));
    }
    let peopleFilterRequest=0,scopePeopleNotice='';const filterPeople=new Map();
    const peopleScopeStamp=()=>JSON.stringify([[...selectedAccounts],store]);
    function peopleInScope(){return page.rows.filter(({card})=>(!selectedAccounts.size||selectedAccounts.has(card.contextAccount||card.account))&&(!store||!(card.contextStore||card.store||page.reviews?.[card.key.id]?.storeId)||store===(card.contextStore||card.store||page.reviews?.[card.key.id]?.storeId))).flatMap(({card})=>page.peopleByCard?.[card.key.type+card.key.id]||[]);}
    async function readFilterPeople(){
        const found=new Map();for(const person of peopleInScope())found.set(person.id,{...person,name:person.displayName||person.name});
        const requestedAccounts=selectedAccounts.size?[...selectedAccounts]:[...allowedAccounts.keys()];
        const accounts=requestedAccounts.filter(id=>(page.editableAccounts||[]).includes(id));
        const teams=await Promise.all(accounts.map(async id=>{const response=await fetch('/app/collaboration/personal/members?'+new URLSearchParams({account:id}),{headers:{Accept:'application/json'}});if(!response.ok)throw Error('People could not be loaded. Please try again.');const people=await response.json();if(!Array.isArray(people))throw Error('People could not be loaded. Please try again.');return people;}));
        for(const team of teams)for(const person of team)found.set(person.id,person);const choices=[...found.values()].sort((a,b)=>(a.name||'').localeCompare(b.name||''));choices.directoryComplete=accounts.length===requestedAccounts.length;return choices;
    }
    function presentPeopleFilters(){
        for(const [role,key,title] of [['assigned','assignedUsers','Assigned to'],['participant','participantUsers','Participants']]){
            const field=root.querySelector('[data-people-filter="'+role+'"]');if(!field)continue;
            let button=field.querySelector('[data-people-choice]');
            if(!button){button=element('button','',field);button.type='button';button.dataset.peopleChoice=role;button.className='people-choice-trigger personal-filter-choice';button.setAttribute('aria-haspopup','dialog');button.setAttribute('aria-expanded','false');}
            button.disabled=false;
            for(const people of Object.values(page.peopleByCard||{}))for(const person of people)if(!filterPeople.has(person.id))filterPeople.set(person.id,{...person,name:person.displayName||person.name});
            const applied=role==='assigned'?selectedAssignees:selectedParticipants;
            const selected=[...applied].map(id=>filterPeople.get(id)||{id,name:'Selected teammate'});
            window.NextAiPeopleChoices?.paintTrigger(button,selected,title);
            if(!selected.length){const icon=window.NextAiIcons?.create('action:assign')||document.createElement('img');if(!icon.getAttribute('src'))icon.src='/images/platform/actions/assign.svg';icon.alt='';icon.classList.add('personal-filter-person-icon');button.querySelector('.people-choice-chips')?.replaceChildren(icon);button.setAttribute('aria-label',title+': All');}
            button.title=button.getAttribute('aria-label');
            button.onclick=async()=>{
                const ticket=++peopleFilterRequest,stamp=peopleScopeStamp();
                let feedback=field.querySelector('[data-people-filter-error]');if(feedback)feedback.remove();button.disabled=true;button.setAttribute('aria-busy','true');
                try{
                    const choices=await readFilterPeople();
                    if(ticket!==peopleFilterRequest||!button.isConnected||stamp!==peopleScopeStamp())return;
                    for(const person of choices)filterPeople.set(person.id,person);
                    window.NextAiPeopleChoices?.open({trigger:button,title:'Filter by '+title.toLowerCase(),clearLabel:'All people',choices,selected:[...applied],onChange:selected=>({selected}),onDone:async selected=>{applied.clear();selected.forEach(id=>applied.add(id));if(role==='assigned'&&scope==='ASSIGNED'&&selected.some(id=>id!==page.priority?.viewerId)){scope='ACTIVE';root.querySelectorAll('[data-personal-scope]').forEach(tab=>{const active=tab.dataset.personalScope===scope;tab.classList.toggle('active',active);if(active)tab.setAttribute('aria-current','page');else tab.removeAttribute('aria-current');});}save();const columns=root.querySelector('#personal-columns');columns.hidden=true;try{await load();columns.hidden=false;}catch{status.textContent='Filters applied; the list could not refresh. Please refresh.';}}});
                }catch(error){if(ticket===peopleFilterRequest&&button.isConnected){feedback=element('p',error.message,field);feedback.dataset.peopleFilterError='';feedback.setAttribute('role','alert');}}
                finally{button.disabled=false;button.removeAttribute('aria-busy');}
            };
        }
    }
    function filteredRows(){
        return page.rows.filter(({card})=>(!selectedAccounts.size||selectedAccounts.has(card.contextAccount||card.account))&&
            (!store||!(card.contextStore||card.store||page.reviews?.[card.key.id]?.storeId)||store===(card.contextStore||card.store||page.reviews?.[card.key.id]?.storeId))&&
            (!appliedType.length||appliedType.includes(card.subjectType||page.reviews?.[card.key.id]?.subjectType))&&matchesPeople(card))
            .sort((a,b)=>{
                if(rankedView())return (a.position??Number.MAX_SAFE_INTEGER)-(b.position??Number.MAX_SAFE_INTEGER);
                const x=page.dates?.[a.card.key.type+a.card.key.id]||'',y=page.dates?.[b.card.key.type+b.card.key.id]||'';
                return (Date.parse(y)-Date.parse(x)||0)||(a.card.key.type+a.card.key.id).localeCompare(b.card.key.type+b.card.key.id);
            });
    }
    root.querySelector('#personal-download').onclick=()=>{
        const cell=value=>{
            let text=String(value??'');
            if(/^[\s]*[=+\-@]|^[\t\r\n]/.test(text))text="'"+text;
            return '"'+text.replaceAll('"','""')+'"';
        };
        const rows=filteredRows().map(({card:c})=>{
            const d=page.reviews?.[c.key.id];
            return [d?.subjectLabel||c.title,c.title,d?.participants||'',d?.createdAt||'',d?.updatedAt||'',d?.assigneeName||'',d?.dueDate||''];
        });
        const csv=[['Attachments','Subject','Conversation','People','Created','Last activity','Assigned to','Due date'],...rows].map(r=>r.map(cell).join(',')).join('\r\n');
        const url=URL.createObjectURL(new Blob(['\uFEFF'+csv],{type:'text/csv;charset=utf-8'}));
        const link=document.createElement('a');link.href=url;link.download='collaboration.csv';link.click();setTimeout(()=>URL.revokeObjectURL(url),1000);
    };
    root.querySelectorAll('[data-personal-scope]').forEach(tab=>{
        tab.onclick=event=>{event.preventDefault();if(busy)return;scope=tab.dataset.personalScope;save();
            root.querySelectorAll('[data-personal-scope]').forEach(t=>{t.classList.toggle('active',t===tab);if(t===tab)t.setAttribute('aria-current','page');else t.removeAttribute('aria-current');});
            placeScopeToggle();load().catch(()=>status.textContent='This view could not be loaded.');};
        tab.classList.toggle('active',tab.dataset.personalScope===scope);
        if(tab.dataset.personalScope===scope)tab.setAttribute('aria-current','page');else tab.removeAttribute('aria-current');
    });
    placeScopeToggle();
    let refreshPending=false,refreshQueued=false;
    function refreshVisibleQueue(event){
        if(refreshPending){if(event?.type==='personal-collaboration-updated')refreshQueued=true;return;}
        if(document.hidden||busy||dragged||pointerDrag||document.querySelector('dialog[open],#collaboration-assignment-choices:popover-open')){refreshQueued=true;return;}
        refreshPending=true;refreshQueued=false;
        const anchor=viewport.capture();
        load(true).then(applied=>{if(applied!==false)viewport.restore(anchor);}).catch(()=>{/* Keep the current usable list on a transient refresh failure. */})
            .finally(()=>{refreshPending=false;if(refreshQueued&&!document.hidden&&!busy&&!dragged&&!pointerDrag&&!document.querySelector('dialog[open],#collaboration-assignment-choices:popover-open'))refreshVisibleQueue();});
    }
    window.addEventListener('personal-collaboration-updated',refreshVisibleQueue);
    window.addEventListener('collaboration-people-closed',()=>refreshVisibleQueue());
    window.addEventListener('focus',refreshVisibleQueue);
    document.addEventListener('visibilitychange',()=>{if(!document.hidden)refreshVisibleQueue();});
    window.addEventListener('pageshow',event=>{if(event.persisted)refreshVisibleQueue();});
    document.addEventListener('close',()=>{if(refreshQueued)queueMicrotask(refreshVisibleQueue);},true);
    document.addEventListener('dragend',()=>{if(refreshQueued)queueMicrotask(refreshVisibleQueue);});
    let searchTimer;
    search.oninput=()=>{save();clearTimeout(searchTimer);searchTimer=setTimeout(()=>load().catch(()=>status.textContent='Search could not be loaded.'),250);};
    load().then(()=>viewport.restore(JSON.parse(sessionStorage.getItem(storage+'.anchor')))).catch(()=>{status.textContent='Your assignments could not be loaded. Refresh to try again.';});
})();
