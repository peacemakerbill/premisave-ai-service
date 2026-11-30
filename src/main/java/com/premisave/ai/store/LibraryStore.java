package com.premisave.ai.store;

import com.premisave.ai.model.Attachment;
import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.model.Report;

import java.util.List;
import java.util.Optional;

/** Reports, uploaded files and the audit trail. The Mongo version is MongoLibraryStore. */
public interface LibraryStore {

    Report save(Report report);

    Optional<Report> report(String id);

    List<Report> reports(String userId, int limit);

    void deleteReport(String id);

    Attachment save(Attachment attachment);

    Optional<Attachment> attachment(String id);

    AuditEntry save(AuditEntry entry);

    /** Newest first. A null userId means everyone. */
    List<AuditEntry> audit(String userId, int limit);

    long countAudit();
}
