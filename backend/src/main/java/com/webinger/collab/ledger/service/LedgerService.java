package com.webinger.collab.ledger.service;

import com.webinger.collab.audit.AuditService;
import com.webinger.collab.common.Ulid;
import com.webinger.collab.ledger.domain.LedgerEntry;
import com.webinger.collab.ledger.repository.LedgerEntryRepository;
import com.webinger.collab.ledger.service.LedgerLines.Account;
import com.webinger.collab.ledger.service.LedgerLines.Line;
import com.webinger.collab.user.domain.User;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Posts balanced transactions (CLAUDE.md §4.1) and answers balance questions. The only writer of
 * ledger_entries. Each posting is also an audit entry (MONEY_MOVEMENT, FR-84), in the caller's transaction.
 */
@Service
public class LedgerService {
    private final LedgerEntryRepository entries;
    private final AuditService audit;
    private final Clock clock;

    public LedgerService(LedgerEntryRepository entries, AuditService audit, Clock clock) {
        this.entries = entries;
        this.audit = audit;
        this.clock = clock;
    }

    /**
     * Validates and stores one transaction. `creatorUserId` is recorded on CREATOR_BALANCE lines so a creator's
     * balance can be summed. Returns the transaction id, or null when there was nothing to post.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public String post(String ref, String memo, List<Line> lines, Long creatorUserId, User actor) {
        return post(ref, memo, lines, creatorUserId, actor, clock.instant());
    }

    /** As {@link #post}, dated `now` (a renewal at its period end, back-dated demo data). */
    @Transactional(propagation = Propagation.MANDATORY)
    public String post(String ref, String memo, List<Line> lines, Long creatorUserId, User actor, Instant now) {
        if (lines.isEmpty()) return null;
        String txnId = Ulid.next(now.toEpochMilli());
        List<Line> kept = LedgerLines.check(txnId, lines);
        for (Line l : kept) {
            entries.save(new LedgerEntry(txnId, ref, l.account(), l.debitCents(), l.creditCents(), l.account() == Account.CREATOR_BALANCE ? creatorUserId : null, memo, now));
        }
        long amount = kept.stream().mapToLong(Line::debitCents).sum();
        audit.record(actor, "MONEY_MOVEMENT", ref.startsWith("payout_") ? "PAYOUT" : ref.startsWith("sub_") ? "SUBSCRIPTION" : "ORDER", ref, memo + ": " + com.webinger.collab.common.Rupees.format(amount), null,
                Map.of("txnId", txnId, "lines", kept.stream().map(l -> Map.of("account", l.account().name(), "debitCents", l.debitCents(), "creditCents", l.creditCents())).toList()));
        return txnId;
    }

    @Transactional(readOnly = true)
    public long balance(String ref, Account account) {
        return entries.balanceOf(ref, account);
    }

    /** A creator's available balance: everything released to them minus payouts. */
    @Transactional(readOnly = true)
    public long creatorBalance(Long creatorUserId) {
        return entries.partyBalance(creatorUserId, Account.CREATOR_BALANCE);
    }

    /** Everything ever released to a creator. */
    @Transactional(readOnly = true)
    public long creatorLifetimeEarned(Long creatorUserId) {
        return entries.partyDebits(creatorUserId, Account.CREATOR_BALANCE);
    }

    /** Approved work released to a creator's balance, newest first: (order ref, amount, when). */
    public record Credit(String ref, long amountCents, java.time.Instant at) {}

    @Transactional(readOnly = true)
    public List<Credit> creatorCredits(Long creatorUserId) {
        return entries.partyCredits(creatorUserId, Account.CREATOR_BALANCE).stream().map(e -> new Credit(e.getRef(), e.getDebitCents(), e.getCreatedAt())).toList();
    }

    /** One ledger line, for the admin finance report. */
    public record EntryView(String txnId, String ref, Account account, long debitCents, long creditCents, Instant createdAt) {}

    /** Every ledger line (admin finance, v3.4). Fine at launch volumes; move to SQL sums when the ledger grows. */
    @Transactional(readOnly = true)
    public List<EntryView> allEntries() {
        return entries.findAll().stream().map(e -> new EntryView(e.getTxnId(), e.getRef(), e.getAccount(), e.getDebitCents(), e.getCreditCents(), e.getCreatedAt())).toList();
    }

    @Transactional(readOnly = true)
    public List<String> unbalancedTransactions() {
        return entries.unbalancedTxnIds();
    }

}
