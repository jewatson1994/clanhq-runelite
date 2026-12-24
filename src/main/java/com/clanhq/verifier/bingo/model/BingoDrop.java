package com.clanhq.verifier.bingo.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class BingoDrop
{
    private final String submissionId;
    private final String eventId;
    private final String rsn;
    private final BingoItem item;
    private final int quantity;
    private final String sourceType;
    private final String activityContext;
    private final String sourceName;
    private final Instant occurredAt;
    private final List<Integer> equippedItemIds;
    private final List<Integer> encounterItemIds;
    private final int cleanStartTicks;

    public BingoDrop(String eventId, String rsn, BingoItem item, int quantity,
        String sourceType, String sourceName, Instant occurredAt)
    {
        this(eventId, rsn, item, quantity, sourceType, sourceName, occurredAt, null);
    }

    public BingoDrop(String eventId, String rsn, BingoItem item, int quantity,
        String sourceType, String sourceName, Instant occurredAt, List<Integer> equippedItemIds)
    {
        this(eventId, rsn, item, quantity, sourceType, sourceName, occurredAt, equippedItemIds, null);
    }

    public BingoDrop(String eventId, String rsn, BingoItem item, int quantity,
        String sourceType, String sourceName, Instant occurredAt, List<Integer> equippedItemIds,
        List<Integer> encounterItemIds)
    {
        this(eventId, rsn, item, quantity, sourceType, sourceName, occurredAt, equippedItemIds,
            encounterItemIds, 0);
    }

    public BingoDrop(String eventId, String rsn, BingoItem item, int quantity,
        String sourceType, String sourceName, Instant occurredAt, List<Integer> equippedItemIds,
        List<Integer> encounterItemIds, int cleanStartTicks)
    {
        this(eventId, rsn, item, quantity, sourceType, sourceName, occurredAt, equippedItemIds,
            encounterItemIds, cleanStartTicks, null);
    }

    public BingoDrop(String eventId, String rsn, BingoItem item, int quantity,
        String sourceType, String sourceName, Instant occurredAt, List<Integer> equippedItemIds,
        List<Integer> encounterItemIds, int cleanStartTicks, String activityContext)
    {
        this(UUID.randomUUID().toString(), eventId, rsn, item, quantity,
            sourceType, sourceName, occurredAt, equippedItemIds, encounterItemIds, cleanStartTicks, activityContext);
    }

    BingoDrop(String submissionId, String eventId, String rsn, BingoItem item,
        int quantity, String sourceType, String sourceName, Instant occurredAt)
    {
        this(submissionId, eventId, rsn, item, quantity, sourceType, sourceName, occurredAt, null, null, 0, null);
    }

    private BingoDrop(String submissionId, String eventId, String rsn, BingoItem item,
        int quantity, String sourceType, String sourceName, Instant occurredAt, List<Integer> equippedItemIds,
        List<Integer> encounterItemIds, int cleanStartTicks, String activityContext)
    {
        this.activityContext = activityContext;
        this.submissionId = Objects.requireNonNull(submissionId);
        this.eventId = Objects.requireNonNull(eventId);
        this.rsn = Objects.requireNonNull(rsn);
        this.item = Objects.requireNonNull(item);
        this.quantity = quantity;
        this.sourceType = Objects.requireNonNull(sourceType);
        this.sourceName = Objects.requireNonNull(sourceName);
        this.occurredAt = Objects.requireNonNull(occurredAt);
        this.equippedItemIds = equippedItemIds == null ? null : List.copyOf(equippedItemIds);
        this.encounterItemIds = encounterItemIds == null ? null : List.copyOf(encounterItemIds);
        this.cleanStartTicks = cleanStartTicks;
    }

    public String getActivityContext() { return activityContext; }
    public String getSubmissionId() { return submissionId; }
    public String getEventId() { return eventId; }
    public String getRsn() { return rsn; }
    public BingoItem getItem() { return item; }
    public int getQuantity() { return quantity; }
    public String getSourceType() { return sourceType; }
    public String getSourceName() { return sourceName; }
    public Instant getOccurredAt() { return occurredAt; }
    public List<Integer> getEquippedItemIds() { return equippedItemIds; }
    public List<Integer> getEncounterItemIds() { return encounterItemIds; }
    public int getCleanStartTicks() { return cleanStartTicks; }
}
