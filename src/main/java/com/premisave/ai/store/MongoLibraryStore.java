package com.premisave.ai.store;

import com.premisave.ai.model.Attachment;
import com.premisave.ai.model.AuditEntry;
import com.premisave.ai.model.Report;

import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/** Reports, uploaded files and the audit trail in MongoDB. */
@Repository
public class MongoLibraryStore implements LibraryStore {

    private final MongoTemplate mongo;

    public MongoLibraryStore(MongoTemplate mongo) {
        this.mongo = mongo;
    }

    @Override
    public Report save(Report report) {
        return mongo.save(report);
    }

    @Override
    public Optional<Report> report(String id) {
        return Optional.ofNullable(mongo.findById(id, Report.class));
    }

    @Override
    public List<Report> reports(String userId, int limit) {
        Query q = Query.query(Criteria.where("userId").is(userId)).with(Sort.by(Sort.Direction.DESC, "createdAt")).limit(Math.max(1, Math.min(limit, 200)));
        q.fields().exclude("content");
        q.fields().exclude("dataBase64");
        return mongo.find(q, Report.class);
    }

    @Override
    public void deleteReport(String id) {
        mongo.remove(Query.query(Criteria.where("_id").is(id)), Report.class);
    }

    @Override
    public Attachment save(Attachment attachment) {
        return mongo.save(attachment);
    }

    @Override
    public Optional<Attachment> attachment(String id) {
        return Optional.ofNullable(mongo.findById(id, Attachment.class));
    }

    @Override
    public AuditEntry save(AuditEntry entry) {
        return mongo.save(entry);
    }

    @Override
    public List<AuditEntry> audit(String userId, int limit) {
        Query q = userId == null || userId.isBlank() ? new Query() : Query.query(Criteria.where("userId").is(userId));
        q.with(Sort.by(Sort.Direction.DESC, "createdAt")).limit(Math.max(1, Math.min(limit, 500)));
        return mongo.find(q, AuditEntry.class);
    }

    @Override
    public long countAudit() {
        return mongo.count(new Query(), AuditEntry.class);
    }
}
