package com.nextaicommerce.platform.collaboration;

import java.util.*;import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.nextaicommerce.platform.fba.FbaShipmentParents;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CollaborationAssignmentRevisionTest {
 @Test void staleChooserRevisionIsCheckedAfterParentLockBeforeChangingAssignees(){
  UUID tenant=UUID.randomUUID(),id=UUID.randomUUID();String actor="owner@example.com";Instant before=Instant.parse("2026-12-07T20:00:00Z"),after=before.plusSeconds(1);var sql=new ArrayList<String>();
  var jdbc=mock(JdbcTemplate.class,inv->{if(inv.getArguments().length>0&&inv.getArgument(0) instanceof String q){sql.add(q);if(inv.getMethod().getName().equals("queryForObject")){Class<?> type=inv.getArgument(1);if(type==Boolean.class)return true;if(type==UUID.class)return id;return "";}}return RETURNS_DEFAULTS.answer(inv);});
  var repository=spy(new CollaborationRepository(jdbc,mock(FbaShipmentParents.class)));
  doReturn(review(id,actor,before),review(id,actor,after)).when(repository).review(tenant,id,actor);
  assertThatThrownBy(()->repository.assign(tenant,id,actor,Set.of(UUID.randomUUID()),true,before)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("another window");
  assertThat(sql).anyMatch(q->q.contains("FOR UPDATE")).noneMatch(q->q.startsWith("DELETE")||q.startsWith("INSERT")||q.startsWith("UPDATE"));
 }
 private static CollaborationRepository.Review review(UUID id,String actor,Instant updated){return new CollaborationRepository.Review(id,"CATALOG","item","Item",null,"CONVERSATION","Task","ACTIVE",actor,null,null,null,updated,updated,null,1,0,"Owner","{}","/app/catalog",false);}
}
