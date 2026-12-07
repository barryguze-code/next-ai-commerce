package com.nextaicommerce.platform.collaboration;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** Static safety contract; actual private aggregate/transaction proof is a local migration check. */
class CollaborationContributionRepairMigrationTest {
 @Test void repairIsPreguardOnlyAndUsesPrivateAuthorEvidenceWithoutChangingHistory()throws Exception{
  String sql=Files.readString(Path.of("src/main/resources/db/migration/V168__collaboration_observed_contributor_backfill.sql"));
  assertThat(sql).contains("INTO STRICT guard_installed_at","version='167' AND success","WHERE r.updated_at < guard_installed_at",
    "m.sender_id IS DISTINCT FROM r.created_by","a.uploaded_by IS DISTINCT FROM r.created_by",
    "lower(m.author_email) IS DISTINCT FROM lower(r.requested_by)","lower(a.uploaded_by_email) IS DISTINCT FROM lower(r.requested_by)");
  assertThat(sql).doesNotContain("SET updated_at","DELETE FROM","UPDATE collaboration_messages","UPDATE collaboration_attachments","updated_at > r.created_at");
  for(String table:new String[]{"collaboration_reviews","collaboration_messages","collaboration_attachments"}){
   assertThat(sql.indexOf("ALTER TABLE "+table+" DISABLE ROW LEVEL SECURITY")).isLessThan(sql.indexOf("UPDATE collaboration_reviews"));
   assertThat(sql.indexOf("ALTER TABLE "+table+" FORCE ROW LEVEL SECURITY")).isGreaterThan(sql.indexOf("END $$"));
  }
  assertThat(sql.indexOf("DISABLE TRIGGER collaboration_metadata_contribution_guard")).isLessThan(sql.indexOf("UPDATE collaboration_reviews"));
  assertThat(sql.indexOf("ENABLE TRIGGER collaboration_metadata_contribution_guard")).isGreaterThan(sql.indexOf("END $$"));
 }
}
