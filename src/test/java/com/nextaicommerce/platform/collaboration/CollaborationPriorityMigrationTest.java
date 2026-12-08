package com.nextaicommerce.platform.collaboration;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class CollaborationPriorityMigrationTest {
    @Test void policiesIndependentlyCheckRealAssignmentAdminOnlyAndBothSourcePermissions() throws Exception {
        String sql=Files.readString(Path.of("src/main/resources/db/migration/V170__delegated_collaboration_priority.sql"));
        assertTrue(sql.contains("manager.role='ADMIN'"));assertFalse(sql.contains("manager.role IN"));
        String write=sql.substring(sql.indexOf("AND (NOT p_write"),sql.indexOf("AND (\n",sql.indexOf("AND (NOT p_write")));
        assertFalse(write.contains("platform_administrators"));assertFalse(write.contains("OWNER"));assertFalse(write.contains("OPERATOR"));
        assertTrue(sql.contains("review.assigned_to=p_owner"));assertTrue(sql.contains("assignment.user_id=p_owner"));assertTrue(sql.contains("team.message_type='TEAM_CHAT'"));
        assertTrue(sql.contains(CollaborationRepository.sourceAccessFor("priority_actor.email")));assertTrue(sql.contains(CollaborationRepository.sourceAccessFor("priority_owner.email")));
        assertFalse(sql.contains("SECURITY DEFINER"));assertFalse(sql.contains("DISABLE ROW LEVEL SECURITY"));assertFalse(sql.contains("NO FORCE ROW LEVEL SECURITY"));
        assertFalse(sql.contains("FOR INSERT"));assertFalse(sql.contains("FOR DELETE"));assertTrue(sql.contains("task_id IS NULL AND collaboration_priority_capability"));
        assertTrue(sql.contains("Delegated priority may change position only"));assertTrue(sql.contains("NEW.revision_token:=gen_random_uuid()"));
    }
}
