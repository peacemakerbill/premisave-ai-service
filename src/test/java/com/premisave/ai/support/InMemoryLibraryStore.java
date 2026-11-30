package com.premisave.ai.support;

import com.premisave.ai.model.Attachment;
import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.model.Report;
import com.premisave.ai.store.LibraryStore;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class InMemoryLibraryStore implements LibraryStore {

    private final Map<String, Report> reports = new LinkedHashMap<>();
    private final Map<String, Attachment> attachments = new LinkedHashMap<>();
    public final List<AuditEntry> audit = Collections.synchronizedList(new ArrayList<>());

    @Override
    public Report save(Report r) {
        reports.put(r.id, r);
        return r;
    }

    @Override
    public Optional<Report> report(String id) {
        return Optional.ofNullable(reports.get(id));
    }

    @Override
    public List<Report> reports(String userId, int limit) {
        return reports.values().stream().filter(r -> userId.equals(r.userId)).limit(limit).toList();
    }

    @Override
    public void deleteReport(String id) {
        reports.remove(id);
    }

    @Override
    public Attachment save(Attachment a) {
        attachments.put(a.id, a);
        return a;
    }

    @Override
    public Optional<Attachment> attachment(String id) {
        return Optional.ofNullable(attachments.get(id));
    }

    @Override
    public AuditEntry save(AuditEntry e) {
        audit.add(e);
        return e;
    }

    @Override
    public List<AuditEntry> audit(String userId, int limit) {
        List<AuditEntry> out = new ArrayList<>();
        for (int i = audit.size() - 1; i >= 0 && out.size() < limit; i--) {
            if (userId == null || userId.equals(audit.get(i).userId)) {
                out.add(audit.get(i));
            }
        }
        return out;
    }

    @Override
    public long countAudit() {
        return audit.size();
    }
}
