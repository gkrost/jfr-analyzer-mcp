package id.mahaat.jfranalyzer.query;

import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import jakarta.inject.Inject;
import jakarta.inject.Singleton;

import org.openjdk.jmc.common.IMCFrame;
import org.openjdk.jmc.common.IMCMethod;
import org.openjdk.jmc.common.IMCStackTrace;
import org.openjdk.jmc.common.IMCThread;
import org.openjdk.jmc.common.IMCType;
import org.openjdk.jmc.common.item.IAccessorKey;
import org.openjdk.jmc.common.item.IItem;
import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.common.item.IItemIterable;
import org.openjdk.jmc.common.item.IMemberAccessor;
import org.openjdk.jmc.common.item.IType;
import org.openjdk.jmc.common.item.ItemFilters;
import org.openjdk.jmc.common.unit.ContentType;
import org.openjdk.jmc.common.unit.IQuantity;
import org.openjdk.jmc.common.unit.KindOfQuantity;
import org.openjdk.jmc.common.unit.UnitLookup;
import org.openjdk.jmc.flightrecorder.JfrAttributes;

import id.mahaat.jfranalyzer.RecordingIdentity;
import id.mahaat.jfranalyzer.RecordingProblem;
import id.mahaat.jfranalyzer.RecordingSource;
import id.mahaat.jfranalyzer.RecordingStore;
import id.mahaat.jfranalyzer.Redactor;
import id.mahaat.jfranalyzer.TimeBound;

@Singleton
public class JfrQueryService {

    private static final int DEFAULT_LIMIT = 20;
    private static final int MAX_LIMIT = 200;
    private static final int DEFAULT_DEPTH = 8;
    private static final int MAX_DEPTH = 64;
    private static final int DEFAULT_TOP = 10;
    private static final int MAX_TOP = 100;
    private static final int DEFAULT_BUCKET_SECONDS = 60;
    private static final int MAX_BUCKET_SECONDS = 86400;
    private static final int MAX_EVENT_LINE = 500;
    private static final int MAX_INLINE_BYTES = 64;

    private static final Set<String> NUMERIC_CONTENT_IDS = numericContentIds();

    private final RecordingCache<RecordingSource.Loaded> recordings;

    public JfrQueryService() {
        this(new RecordingCache<>());
    }

    @Inject
    public JfrQueryService(RecordingStore store) {
        this(store.cache());
    }

    public JfrQueryService(RecordingCache<RecordingSource.Loaded> recordings) {
        this.recordings = Objects.requireNonNull(recordings, "recordings");
    }

    public String eventTypes(String jfrFilePath) {
        RecordingSource.Loaded loaded = open(jfrFilePath);
        return finish(loaded, formatEventTypes(loaded.items()));
    }

    public String formatEventTypes(IItemCollection items) {
        Map<String, Long> counts = new HashMap<>();
        long total = 0L;
        for (IItemIterable iterable : items) {
            IType<IItem> itemType = iterable.getType();
            if (itemType == null || itemType.getIdentifier() == null) {
                continue;
            }
            long count = iterable.getItemCount();
            counts.merge(itemType.getIdentifier(), Long.valueOf(count), Long::sum);
            total += count;
        }
        List<Map.Entry<String, Long>> rows = new ArrayList<>(counts.entrySet());
        Comparator<Map.Entry<String, Long>> byCountDesc = Comparator
                .comparingLong((Map.Entry<String, Long> entry) -> entry.getValue().longValue())
                .reversed();
        rows.sort(byCountDesc.thenComparing(Map.Entry::getKey));
        StringBuilder builder = new StringBuilder();
        appendSpan(builder, spanMillis(items));
        builder.append("events\t").append(total).append('\n');
        for (Map.Entry<String, Long> row : rows) {
            builder.append(row.getValue().longValue()).append('\t').append(row.getKey()).append('\n');
        }
        return builder.toString();
    }

    public String events(String jfrFilePath, String type, Long fromMillis, Long toMillis, Integer limit, Integer depth) {
        return events(jfrFilePath, type, fromMillis, toMillis, limit, depth, null);
    }

    public String events(String jfrFilePath, String type, Long fromMillis, Long toMillis, Integer limit, Integer depth,
            Boolean includeSensitive) {
        return events(jfrFilePath, type, fromMillis, toMillis, limit, depth, includeSensitive, null, null);
    }

    public String events(String jfrFilePath, String type, Long fromMillis, Long toMillis, Integer limit, Integer depth,
            Boolean includeSensitive, String from, String to) {
        return events(jfrFilePath, type, fromMillis, toMillis, limit, depth, includeSensitive, from, to, null);
    }

    public String events(String jfrFilePath, String type, Long fromMillis, Long toMillis, Integer limit, Integer depth,
            Boolean includeSensitive, String from, String to, String where) {
        RecordingSource.Loaded loaded = open(jfrFilePath);
        TimeBound.Window window = resolveWindow(loaded.items(), fromMillis, toMillis, from, to);
        RecordingIdentity identity = RecordingIdentity.from(loaded.items());
        return finish(loaded, eventsIn(loaded.items(), type, window.fromMillis(), window.toMillis(), limit, depth,
                includeSensitive, line -> Redactor.redact(line, identity), Where.parse(where)));
    }

    private String eventsIn(IItemCollection recording, String type, Long fromMillis, Long toMillis, Integer limit,
            Integer depth, Boolean includeSensitive, UnaryOperator<String> redactor, Where where) {
        int resolvedLimit = bound(limit, DEFAULT_LIMIT, MAX_LIMIT, "limit");
        int resolvedDepth = bound(depth, DEFAULT_DEPTH, MAX_DEPTH, "depth");
        validateWindow(fromMillis, toMillis);
        IItemCollection items = ofType(recording, type);
        Where.Joins joins = new JoinResolver(recording, includeSensitive);
        StringBuilder builder = new StringBuilder();
        int emitted = 0;
        for (IItemIterable iterable : items) {
            if (emitted >= resolvedLimit) {
                break;
            }
            IType<IItem> itemType = iterable.getType();
            List<FieldReader> itemFields = readers(itemType);
            String typeId = itemType == null || itemType.getIdentifier() == null ? type : itemType.getIdentifier();
            Predicate<IItem> filter = filterFor(where, itemFields, typeId, includeSensitive, joins);
            IMemberAccessor<IQuantity, IItem> startAccessor = JfrAttributes.START_TIME.getAccessor(itemType);
            for (IItem item : iterable) {
                if (emitted >= resolvedLimit) {
                    break;
                }
                Long epoch = startEpoch(startAccessor, item);
                if (!withinWindow(epoch, fromMillis, toMillis) || !filter.test(item)) {
                    continue;
                }
                long stamp = epoch == null ? 0L : epoch.longValue();
                builder.append(formatEvent(typeId, stamp, item, itemFields, resolvedDepth, includeSensitive, redactor));
                builder.append('\n');
                emitted++;
            }
        }
        return builder.toString();
    }

    public String aggregate(String jfrFilePath, String type, String groupBy, String field, String weightField,
            Integer depth, Integer top, Long fromMillis, Long toMillis) {
        return aggregate(jfrFilePath, type, groupBy, field, weightField, depth, top, fromMillis, toMillis, null);
    }

    public String aggregate(String jfrFilePath, String type, String groupBy, String field, String weightField,
            Integer depth, Integer top, Long fromMillis, Long toMillis, Boolean includeSensitive) {
        return aggregate(jfrFilePath, type, groupBy, field, weightField, depth, top, fromMillis, toMillis,
                includeSensitive, null, null, null, null, null);
    }

    public String aggregate(String jfrFilePath, String type, String groupBy, String field, String weightField,
            Integer depth, Integer top, Long fromMillis, Long toMillis, Boolean includeSensitive, String from,
            String to, String frames, String includePrefixes, String excludePrefixes) {
        return aggregate(jfrFilePath, type, groupBy, field, weightField, depth, top, fromMillis, toMillis, includeSensitive,
                from, to, frames, includePrefixes, excludePrefixes, null);
    }

    public String aggregate(String jfrFilePath, String type, String groupBy, String field, String weightField,
            Integer depth, Integer top, Long fromMillis, Long toMillis, Boolean includeSensitive, String from,
            String to, String frames, String includePrefixes, String excludePrefixes, String where) {
        RecordingSource.Loaded loaded = open(jfrFilePath);
        TimeBound.Window window = resolveWindow(loaded.items(), fromMillis, toMillis, from, to);
        return finish(loaded, aggregateItems(loaded.items(), type, groupBy, field, weightField, depth, top,
                window.fromMillis(), window.toMillis(), includeSensitive, frames, includePrefixes, excludePrefixes, where));
    }

    public String aggregateItems(IItemCollection recording, String type, String groupBy, String field, String weightField,
            Integer depth, Integer top, Long fromMillis, Long toMillis) {
        return aggregateItems(recording, type, groupBy, field, weightField, depth, top, fromMillis, toMillis, null);
    }

    public String aggregateItems(IItemCollection recording, String type, String groupBy, String field, String weightField,
            Integer depth, Integer top, Long fromMillis, Long toMillis, Boolean includeSensitive) {
        return aggregateItems(recording, type, groupBy, field, weightField, depth, top, fromMillis, toMillis,
                includeSensitive, null, null, null);
    }

    public String aggregateItems(IItemCollection recording, String type, String groupBy, String field, String weightField,
            Integer depth, Integer top, Long fromMillis, Long toMillis, Boolean includeSensitive, String frames,
            String includePrefixes, String excludePrefixes) {
        return aggregateItems(recording, type, groupBy, field, weightField, depth, top, fromMillis, toMillis, includeSensitive,
                frames, includePrefixes, excludePrefixes, null);
    }

    public String aggregateItems(IItemCollection recording, String type, String groupBy, String field, String weightField,
            Integer depth, Integer top, Long fromMillis, Long toMillis, Boolean includeSensitive, String frames,
            String includePrefixes, String excludePrefixes, String whereText) {
        Where where = Where.parse(whereText);
        GroupMode mode = parseGroupBy(groupBy);
        FramePolicy framePolicy = FramePolicy.parse(frames, includePrefixes, excludePrefixes);
        String groupFieldName = validateGroupField(mode, field);
        String weightName = blankToNull(weightField);
        int resolvedDepth = bound(depth, DEFAULT_DEPTH, MAX_DEPTH, "depth");
        int resolvedTop = bound(top, DEFAULT_TOP, MAX_TOP, "top");
        validateWindow(fromMillis, toMillis);
        IItemCollection items = ofType(recording, type);
        Map<String, Group> groups = new HashMap<>();
        Where.Joins joins = new JoinResolver(recording, includeSensitive);
        String weightUnit = null;
        for (IItemIterable iterable : items) {
            IType<IItem> itemType = iterable.getType();
            List<FieldReader> itemFields = readers(itemType);
            Predicate<IItem> filter = filterFor(where, itemFields, type, includeSensitive, joins);
            FieldReader groupField = null;
            if (mode == GroupMode.FIELD) {
                groupField = findReader(itemFields, groupFieldName);
                if (groupField == null) {
                    throw new QueryException("Unknown field: " + groupFieldName);
                }
            }
            FieldReader weightReader = null;
            if (weightName != null) {
                weightReader = findReader(itemFields, weightName);
                if (weightReader == null) {
                    throw new QueryException("Unknown field: " + weightName);
                }
                requireNumeric(weightReader);
                if (isTimeSpan(weightReader.contentType)) {
                    weightUnit = "ms";
                }
            }
            IMemberAccessor<IQuantity, IItem> startAccessor = JfrAttributes.START_TIME.getAccessor(itemType);
            IMemberAccessor<IMCStackTrace, IItem> stackAccessor = JfrAttributes.EVENT_STACKTRACE.getAccessor(itemType);
            IMemberAccessor<IMCThread, IItem> threadAccessor = JfrAttributes.EVENT_THREAD.getAccessor(itemType);
            String typeId = itemType == null || itemType.getIdentifier() == null ? type : itemType.getIdentifier();
            for (IItem item : iterable) {
                Long epoch = startEpoch(startAccessor, item);
                if (!withinWindow(epoch, fromMillis, toMillis) || !filter.test(item)) {
                    continue;
                }
                List<String> keys = mode == GroupMode.PACKAGE
                        ? packageKeys(stackAccessor == null ? null : stackAccessor.getMember(item), resolvedPackageDepth(depth), framePolicy)
                        : List.of(groupKey(mode, typeId, item, resolvedDepth, groupField, stackAccessor, threadAccessor,
                                includeSensitive, framePolicy));
                Double value = weightReader == null ? null : weight(weightReader, item);
                for (String key : keys) {
                    Group group = groups.computeIfAbsent(key, Group::new);
                    group.count++;
                    if (value != null) {
                        group.weights.add(value);
                    }
                }
            }
        }
        return formatGroups(groups, weightName != null, resolvedTop, weightUnit);
    }

    public String timeseries(String jfrFilePath, String type, Integer bucketSeconds, String field, Long fromMillis,
            Long toMillis) {
        return timeseries(jfrFilePath, type, bucketSeconds, field, fromMillis, toMillis, null);
    }

    public String timeseries(String jfrFilePath, String type, Integer bucketSeconds, String field, Long fromMillis,
            Long toMillis, Boolean includeSensitive) {
        return timeseries(jfrFilePath, type, bucketSeconds, field, fromMillis, toMillis, includeSensitive, null, null);
    }

    public String timeseries(String jfrFilePath, String type, Integer bucketSeconds, String field, Long fromMillis,
            Long toMillis, Boolean includeSensitive, String from, String to) {
        return timeseries(jfrFilePath, type, bucketSeconds, field, fromMillis, toMillis, includeSensitive, from, to, null);
    }

    public String timeseries(String jfrFilePath, String type, Integer bucketSeconds, String field, Long fromMillis,
            Long toMillis, Boolean includeSensitive, String from, String to, String where) {
        RecordingSource.Loaded loaded = open(jfrFilePath);
        TimeBound.Window window = resolveWindow(loaded.items(), fromMillis, toMillis, from, to);
        return finish(loaded, timeseriesIn(loaded.items(), type, bucketSeconds, field, window.fromMillis(),
                window.toMillis(), includeSensitive, Where.parse(where)));
    }

    public long[] spanMillis(IItemCollection items) {
        Long min = null;
        Long max = null;
        if (items == null) {
            return null;
        }
        for (IItemIterable iterable : items) {
            IMemberAccessor<IQuantity, IItem> startAccessor = JfrAttributes.START_TIME.getAccessor(iterable.getType());
            for (IItem item : iterable) {
                Long epoch = startEpoch(startAccessor, item);
                if (epoch == null) {
                    continue;
                }
                if (min == null || epoch.longValue() < min.longValue()) {
                    min = epoch;
                }
                if (max == null || epoch.longValue() > max.longValue()) {
                    max = epoch;
                }
            }
        }
        if (min == null || max == null) {
            return null;
        }
        return new long[] { min.longValue(), max.longValue() };
    }

    private static void appendSpan(StringBuilder builder, long[] span) {
        if (span == null) {
            builder.append("start\tunknown\nend\tunknown\nduration\tunknown\n");
            return;
        }
        long duration = Math.max(0L, span[1] - span[0]);
        builder.append("start\t").append(Instant.ofEpochMilli(span[0])).append('\n');
        builder.append("end\t").append(Instant.ofEpochMilli(span[1])).append('\n');
        builder.append("duration\t").append(duration).append('\t').append(formatDuration(duration)).append('\n');
    }

    private static String formatDuration(long millis) {
        if (millis < 1000L) {
            return millis + "ms";
        }
        long seconds = millis / 1000L;
        long hours = seconds / 3600L;
        long minutes = (seconds % 3600L) / 60L;
        long remain = seconds % 60L;
        StringBuilder text = new StringBuilder();
        if (hours > 0L) {
            text.append(hours).append('h');
        }
        if (minutes > 0L) {
            text.append(minutes).append('m');
        }
        if (remain > 0L || text.length() == 0) {
            text.append(remain).append('s');
        }
        return text.toString();
    }

    private TimeBound.Window resolveWindow(IItemCollection items, Long fromMillis, Long toMillis, String from,
            String to) {
        try {
            TimeBound.Window window = TimeBound.resolve(fromMillis, from, toMillis, to, spanMillis(items));
            validateWindow(window.fromMillis(), window.toMillis());
            return window;
        } catch (RecordingProblem problem) {
            throw new QueryException(problem.getMessage(), problem);
        }
    }

    private String timeseriesIn(IItemCollection recording, String type, Integer bucketSeconds, String field,
            Long fromMillis, Long toMillis, Boolean includeSensitive, Where where) {
        int resolvedBucket = boundBucket(bucketSeconds);
        String fieldName = blankToNull(field);
        validateWindow(fromMillis, toMillis);
        IItemCollection items = ofType(recording, type);
        SensitiveValues.rejectTimeseries(type, fieldName, includeSensitive);
        long bucketMillis = resolvedBucket * 1000L;
        Map<Long, Bucket> buckets = new TreeMap<>();
        Where.Joins joins = new JoinResolver(recording, includeSensitive);
        for (IItemIterable iterable : items) {
            IType<IItem> itemType = iterable.getType();
            Predicate<IItem> filter = filterFor(where, readers(itemType), type, includeSensitive, joins);
            FieldReader valueField = null;
            if (fieldName != null) {
                valueField = findReader(readers(itemType), fieldName);
                if (valueField == null) {
                    throw new QueryException("Unknown field: " + fieldName);
                }
                requireNumeric(valueField);
            }
            IMemberAccessor<IQuantity, IItem> startAccessor = JfrAttributes.START_TIME.getAccessor(itemType);
            for (IItem item : iterable) {
                Long epoch = startEpoch(startAccessor, item);
                if (!withinWindow(epoch, fromMillis, toMillis) || !filter.test(item)) {
                    continue;
                }
                long stamp = epoch == null ? 0L : epoch.longValue();
                long bucketStart = Math.floorDiv(stamp, bucketMillis) * bucketMillis;
                Bucket bucket = buckets.computeIfAbsent(Long.valueOf(bucketStart), ignored -> new Bucket());
                bucket.count++;
                if (valueField != null) {
                    Double value = weight(valueField, item);
                    if (value != null) {
                        bucket.sum += value.doubleValue();
                        bucket.values.add(value);
                    }
                }
            }
        }
        StringBuilder builder = new StringBuilder();
        for (Map.Entry<Long, Bucket> entry : buckets.entrySet()) {
            builder.append(entry.getKey().longValue()).append('\t').append(entry.getValue().count);
            if (fieldName != null) {
                // sum, then the same statistics as aggregate: max, p50, p90, p99 (time spans in ms)
                List<Double> sorted = new ArrayList<>(entry.getValue().values);
                sorted.sort(Comparator.naturalOrder());
                builder.append('\t').append(formatNumber(entry.getValue().sum));
                builder.append('\t').append(formatNumber(max(sorted)));
                builder.append('\t').append(formatNumber(nearestRank(sorted, 50.0d)));
                builder.append('\t').append(formatNumber(nearestRank(sorted, 90.0d)));
                builder.append('\t').append(formatNumber(nearestRank(sorted, 99.0d)));
            }
            builder.append('\n');
        }
        return builder.toString();
    }

    private RecordingSource.Loaded open(String filePath) {
        if (filePath == null || filePath.isBlank()) {
            throw new QueryException("JFR file path is required");
        }
        final Path path;
        try {
            path = Path.of(filePath);
        } catch (InvalidPathException exception) {
            throw new QueryException("JFR file does not exist: " + filePath, exception);
        }
        try {
            if (!Files.exists(path)) {
                throw new QueryException("JFR file does not exist: " + filePath);
            }
            RecordingCache.Key key = RecordingSource.cacheKey(path);
            return recordings.load(key, () -> readRecording(path));
        } catch (QueryException exception) {
            throw exception;
        } catch (RecordingProblem exception) {
            throw new QueryException(exception.getMessage(), exception);
        } catch (RuntimeException exception) {
            throw new QueryException("Failed to load JFR recording: " + messageOf(exception), exception);
        }
    }

    private static RecordingSource.Loaded readRecording(Path path) {
        try {
            return RecordingSource.load(path.toString());
        } catch (RecordingProblem exception) {
            throw new QueryException(exception.getMessage(), exception);
        }
    }

    private static String finish(RecordingSource.Loaded loaded, String body) {
        String text = body;
        if (!loaded.warnings().isEmpty()) {
            StringBuilder builder = new StringBuilder();
            for (String warning : loaded.warnings()) {
                builder.append("warning: ").append(warning).append('\n');
            }
            builder.append(body);
            text = builder.toString();
        }
        return Redactor.redact(text, RecordingIdentity.from(loaded.items()));
    }

    private static IItemCollection ofType(IItemCollection items, String type) {
        if (type == null || type.isBlank()) {
            throw new QueryException("Event type is required");
        }
        boolean known = false;
        for (IItemIterable iterable : items) {
            IType<IItem> itemType = iterable.getType();
            if (itemType != null && type.equals(itemType.getIdentifier())) {
                known = true;
                break;
            }
        }
        if (!known) {
            throw new QueryException("Unknown event type: " + type);
        }
        return items.apply(ItemFilters.type(type));
    }

    private static String formatEvent(String typeId, long epochMillis, IItem item, List<FieldReader> itemFields, int depth,
            Boolean includeSensitive, UnaryOperator<String> redactor) {
        StringBuilder line = new StringBuilder();
        line.append(epochMillis);
        for (FieldReader reader : itemFields) {
            String rendered = renderField(typeId, reader, item, depth, includeSensitive);
            if (rendered == null) {
                continue;
            }
            line.append(" | ").append(reader.name).append('=').append(rendered);
        }
        // redact first: a cut line can hold half an address that no rule would recognise any more
        return cap(redactor.apply(line.toString()), MAX_EVENT_LINE);
    }

    private static String renderField(String typeId, FieldReader reader, IItem item, int depth,
            Boolean includeSensitive) {
        if (SensitiveValues.withhold(typeId, reader.name, includeSensitive)) {
            return SensitiveValues.render(typeId, reader.name, null, includeSensitive);
        }
        return renderValue(reader.read(item), depth);
    }

    private static String formatGroups(Map<String, Group> groups, boolean weighted, int top, String unit) {
        List<Group> ranked = new ArrayList<>(groups.values());
        ranked.sort((left, right) -> compareGroups(left, right, weighted));
        StringBuilder builder = new StringBuilder();
        if (weighted) {
            String u = unit == null ? "" : "[" + unit + "]";
            builder.append("count\tsum").append(u).append("\tmax").append(u).append("\tp50").append(u).append("\tp90")
                    .append(u).append("\tp99").append(u).append("\tkey\n");
        } else {
            builder.append("count\tkey\n");
        }
        int limit = Math.min(top, ranked.size());
        for (int index = 0; index < limit; index++) {
            Group group = ranked.get(index);
            builder.append(group.count);
            if (weighted) {
                List<Double> sorted = new ArrayList<>(group.weights);
                sorted.sort(Comparator.naturalOrder());
                builder.append('\t').append(formatNumber(sum(sorted)));
                builder.append('\t').append(formatNumber(max(sorted)));
                builder.append('\t').append(formatNumber(nearestRank(sorted, 50.0d)));
                builder.append('\t').append(formatNumber(nearestRank(sorted, 90.0d)));
                builder.append('\t').append(formatNumber(nearestRank(sorted, 99.0d)));
            }
            builder.append('\t').append(group.key).append('\n');
        }
        return builder.toString();
    }

    private static int compareGroups(Group left, Group right, boolean weighted) {
        int comparison;
        if (weighted) {
            comparison = Double.compare(sum(right.weights), sum(left.weights));
        } else {
            comparison = Long.compare(right.count, left.count);
        }
        if (comparison != 0) {
            return comparison;
        }
        return left.key.compareTo(right.key);
    }

    private static String groupKey(GroupMode mode, String typeId, IItem item, int depth, FieldReader groupField,
            IMemberAccessor<IMCStackTrace, IItem> stackAccessor, IMemberAccessor<IMCThread, IItem> threadAccessor,
            Boolean includeSensitive, FramePolicy framePolicy) {
        return switch (mode) {
            case STACK -> stackKey(stackAccessor == null ? null : stackAccessor.getMember(item), depth, framePolicy);
            case THREAD -> threadKey(threadAccessor == null ? null : threadAccessor.getMember(item));
            case FIELD -> fieldKey(typeId, groupField, item, depth, includeSensitive);
            case PACKAGE -> throw new IllegalStateException("package grouping is inclusive; see packageKeys");
            case ALL -> "all";
        };
    }

    // groupBy=package: an event counts once for every distinct package its stack passes through (inclusive), so a cost
    // spread over many different stacks (for example TLS under sun.security) still shows its share. depth is the number
    // of package segments kept (default 3, max 8); the frame policy decides which frames are looked at.
    private static int resolvedPackageDepth(Integer depth) {
        int value = depth == null ? 3 : depth.intValue();
        if (value < 1 || value > 8) {
            throw new QueryException("depth must be between 1 and 8 for groupBy=package");
        }
        return value;
    }

    private static List<String> packageKeys(IMCStackTrace trace, int segments, FramePolicy framePolicy) {
        if (trace == null || trace.getFrames() == null || trace.getFrames().isEmpty()) {
            return List.of("(no stack)");
        }
        java.util.LinkedHashSet<String> packages = new java.util.LinkedHashSet<>();
        for (IMCFrame frame : trace.getFrames()) {
            String typeName = typeName(frame);
            if (typeName == null || !framePolicy.keep(typeName)) {
                continue;
            }
            int lastDot = typeName.lastIndexOf('.');
            if (lastDot <= 0) {
                continue;
            }
            String[] parts = typeName.substring(0, lastDot).split("[.]");
            packages.add(String.join(".", java.util.Arrays.copyOf(parts, Math.min(segments, parts.length))));
        }
        return packages.isEmpty() ? List.of("(no kept frame)") : List.copyOf(packages);
    }

    private static String stackKey(IMCStackTrace trace, int depth, FramePolicy framePolicy) {
        if (trace == null || trace.getFrames() == null || trace.getFrames().isEmpty()) {
            return "(no stack)";
        }
        List<String> chosen = new ArrayList<>();
        for (IMCFrame frame : trace.getFrames()) {
            if (chosen.size() >= depth) {
                break;
            }
            if (framePolicy.keep(typeName(frame))) {
                chosen.add(formatFrame(frame));
            }
        }
        if (chosen.isEmpty()) {
            chosen.add(formatFrame(trace.getFrames().get(0)));
        }
        return String.join(" < ", chosen);
    }

    private static String threadKey(IMCThread thread) {
        if (thread == null || thread.getThreadName() == null || thread.getThreadName().isBlank()) {
            return "(no thread)";
        }
        // a name is a label of a chunk and a pool reuses it; the id is the thread (issue #24)
        String name = sanitize(thread.getThreadName());
        return thread.getThreadId() == null ? name : name + "#" + thread.getThreadId();
    }

    private static String fieldKey(String typeId, FieldReader reader, IItem item, int depth, Boolean includeSensitive) {
        String rendered = renderField(typeId, reader, item, depth, includeSensitive);
        if (rendered == null || rendered.isBlank()) {
            return "(null)";
        }
        return rendered;
    }

    private static String stackText(IMCStackTrace trace, int depth) {
        if (trace == null || trace.getFrames() == null || trace.getFrames().isEmpty()) {
            return "";
        }
        List<String> frames = new ArrayList<>();
        for (IMCFrame frame : trace.getFrames()) {
            if (frames.size() >= depth) {
                break;
            }
            frames.add(formatFrame(frame));
        }
        return String.join(" < ", frames);
    }

    private static String formatFrame(IMCFrame frame) {
        if (frame == null || frame.getMethod() == null) {
            return "(unknown)";
        }
        IMCMethod method = frame.getMethod();
        String owner = typeName(frame);
        if (owner == null || owner.isBlank()) {
            owner = "(unknown)";
        }
        String methodName = method.getMethodName() == null ? "(unknown)" : method.getMethodName();
        String rendered = owner + "." + methodName;
        Integer line = frame.getFrameLineNumber();
        if (line != null && line.intValue() >= 0) {
            rendered = rendered + ":" + line.intValue();
        }
        return sanitize(rendered);
    }

    private static String typeName(IMCFrame frame) {
        if (frame == null || frame.getMethod() == null || frame.getMethod().getType() == null) {
            return null;
        }
        IMCType type = frame.getMethod().getType();
        if (type.getFullName() != null && !type.getFullName().isBlank()) {
            return type.getFullName();
        }
        String simple = type.getTypeName();
        if (type.getPackage() != null && type.getPackage().getName() != null && !type.getPackage().getName().isBlank()) {
            if (simple == null || simple.isBlank()) {
                return type.getPackage().getName();
            }
            return type.getPackage().getName() + "." + simple;
        }
        return simple;
    }

    private static String renderValue(Object value, int depth) {
        if (value == null) {
            return null;
        }
        if (value instanceof byte[] bytes) {
            if (bytes.length > MAX_INLINE_BYTES) {
                return null;
            }
            return toHex(bytes);
        }
        if (value instanceof IQuantity quantity) {
            if (Where.Units.isTimeSpan(quantity)) {
                return formatNumber(quantity.doubleValueIn(UnitLookup.MILLISECOND)) + "ms";
            }
            return sanitize(quantity.toString());
        }
        if (value instanceof IMCStackTrace trace) {
            String text = stackText(trace, depth);
            if (text.isEmpty()) {
                return null;
            }
            return text;
        }
        if (value instanceof IMCThread thread) {
            if (thread.getThreadName() == null || thread.getThreadName().isBlank()) {
                return "(no thread)";
            }
            return sanitize(thread.getThreadName());
        }
        if (value instanceof IMCFrame frame) {
            return formatFrame(frame);
        }
        if (value instanceof IMCMethod method) {
            String owner = method.getType() == null ? "(unknown)" : method.getType().getFullName();
            String methodName = method.getMethodName() == null ? "(unknown)" : method.getMethodName();
            return sanitize((owner == null ? "(unknown)" : owner) + "." + methodName);
        }
        if (value instanceof IMCType type) {
            return type.getFullName() == null ? null : sanitize(type.getFullName());
        }
        return sanitize(String.valueOf(value));
    }

    private static String toHex(byte[] bytes) {
        StringBuilder builder = new StringBuilder(bytes.length * 2);
        for (byte value : bytes) {
            int unsigned = value & 0xFF;
            builder.append(Character.forDigit(unsigned >>> 4, 16));
            builder.append(Character.forDigit(unsigned & 0x0F, 16));
        }
        return builder.toString();
    }

    private static String sanitize(String value) {
        return value.replace('\t', ' ').replace('\r', ' ').replace('\n', ' ');
    }

    private static List<FieldReader> readers(IType<IItem> type) {
        List<FieldReader> readers = new ArrayList<>();
        if (type == null) {
            return readers;
        }
        for (IAccessorKey<?> key : type.getAccessorKeys().keySet()) {
            String name = key.getIdentifier();
            if (name == null || name.isBlank()) {
                continue;
            }
            IMemberAccessor<Object, IItem> accessor = memberAccessor(type, key);
            if (accessor == null) {
                continue;
            }
            readers.add(new FieldReader(name, accessor, key.getContentType()));
        }
        readers.sort(Comparator.comparing(reader -> reader.name));
        return readers;
    }

    @SuppressWarnings("unchecked")
    private static IMemberAccessor<Object, IItem> memberAccessor(IType<IItem> type, IAccessorKey<?> key) {
        return type.getAccessor((IAccessorKey<Object>) key);
    }

    private static FieldReader findReader(List<FieldReader> readers, String name) {
        for (FieldReader reader : readers) {
            if (reader.name.equals(name)) {
                return reader;
            }
        }
        return null;
    }

    private static void requireNumeric(FieldReader reader) {
        if (!isNumeric(reader.contentType)) {
            throw new QueryException("Field is not numeric: " + reader.name);
        }
    }

    private static boolean isNumeric(ContentType<?> contentType) {
        if (contentType == null) {
            return false;
        }
        if (contentType instanceof KindOfQuantity<?>) {
            return true;
        }
        String identifier = contentType.getIdentifier();
        return identifier != null && NUMERIC_CONTENT_IDS.contains(identifier);
    }

    private static Double weight(FieldReader reader, IItem item) {
        Object raw = reader.read(item);
        if (raw == null) {
            return null;
        }
        if (raw instanceof IQuantity quantity) {
            // a time span is always in milliseconds, whatever the recording stores (ticks, ns): see isTimeSpan
            return Double.valueOf(Where.Units.isTimeSpan(quantity) ? quantity.doubleValueIn(UnitLookup.MILLISECOND)
                    : quantity.doubleValue());
        }
        if (raw instanceof Number number) {
            return Double.valueOf(number.doubleValue());
        }
        throw new QueryException("Field is not numeric: " + reader.name);
    }

    private static Long startEpoch(IMemberAccessor<IQuantity, IItem> startAccessor, IItem item) {
        if (startAccessor == null) {
            return null;
        }
        IQuantity start = startAccessor.getMember(item);
        if (start == null) {
            return null;
        }
        return Long.valueOf(start.clampedLongValueIn(UnitLookup.EPOCH_MS));
    }

    private static boolean withinWindow(Long epoch, Long fromMillis, Long toMillis) {
        if (epoch == null) {
            return fromMillis == null && toMillis == null;
        }
        if (fromMillis != null && epoch.longValue() < fromMillis.longValue()) {
            return false;
        }
        if (toMillis != null && epoch.longValue() > toMillis.longValue()) {
            return false;
        }
        return true;
    }

    private static GroupMode parseGroupBy(String groupBy) {
        if (groupBy == null || groupBy.isBlank()) {
            throw new QueryException("groupBy is required");
        }
        String normalized = groupBy.trim().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "stack" -> GroupMode.STACK;
            case "thread" -> GroupMode.THREAD;
            case "field" -> GroupMode.FIELD;
            case "package" -> GroupMode.PACKAGE;
            case "all" -> GroupMode.ALL;
            default -> throw new QueryException(
                    "Unknown groupBy: " + groupBy + " (expected stack, thread, field, package, or all)");
        };
    }

    private static String validateGroupField(GroupMode mode, String field) {
        String name = blankToNull(field);
        if (mode == GroupMode.FIELD) {
            if (name == null) {
                throw new QueryException("field is required when groupBy is field");
            }
            return name;
        }
        if (name != null) {
            throw new QueryException("field is only valid when groupBy is field");
        }
        return null;
    }

    private static void validateWindow(Long fromMillis, Long toMillis) {
        if (fromMillis != null && toMillis != null && fromMillis.longValue() > toMillis.longValue()) {
            throw new QueryException("fromMillis is after toMillis");
        }
    }

    private static int bound(Integer value, int defaultValue, int max, String name) {
        int resolved = value == null ? defaultValue : value.intValue();
        if (resolved < 1 || resolved > max) {
            throw new QueryException(name + " must be between 1 and " + max);
        }
        return resolved;
    }

    private static int boundBucket(Integer bucketSeconds) {
        int resolved = bucketSeconds == null ? DEFAULT_BUCKET_SECONDS : bucketSeconds.intValue();
        if (resolved < 1 || resolved > MAX_BUCKET_SECONDS) {
            throw new QueryException("bucketSeconds must be between 1 and " + MAX_BUCKET_SECONDS);
        }
        return resolved;
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static String messageOf(Throwable exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return exception.toString();
        }
        return message;
    }

    private static String cap(String line, int maxChars) {
        if (line.length() <= maxChars) {
            return line;
        }
        if (maxChars <= 3) {
            return line.substring(0, maxChars);
        }
        return line.substring(0, maxChars - 3) + "...";
    }

    private static double sum(List<Double> values) {
        double total = 0.0d;
        for (Double value : values) {
            total += value.doubleValue();
        }
        return total;
    }

    private static double max(List<Double> sortedAscending) {
        if (sortedAscending.isEmpty()) {
            return 0.0d;
        }
        return sortedAscending.get(sortedAscending.size() - 1).doubleValue();
    }

    // Nearest-rank: 1-based index ceil(percentile/100 * n) into the sorted values.
    private static double nearestRank(List<Double> sortedAscending, double percentile) {
        int size = sortedAscending.size();
        if (size == 0) {
            return 0.0d;
        }
        int rank = (int) Math.ceil(percentile / 100.0d * size);
        if (rank < 1) {
            rank = 1;
        }
        if (rank > size) {
            rank = size;
        }
        return sortedAscending.get(rank - 1).doubleValue();
    }

    private static String formatNumber(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return "0";
        }
        double rounded = Math.rint(value);
        if (Double.compare(rounded, value) == 0 && rounded >= Long.MIN_VALUE && rounded <= Long.MAX_VALUE) {
            return Long.toString((long) rounded);
        }
        // at most three decimals: a millisecond value from a tick count has no more precision than that
        return new java.math.BigDecimal(value).setScale(3, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
    }

    private static boolean isTimeSpan(ContentType<?> contentType) {
        return contentType != null && UnitLookup.TIMESPAN.getIdentifier().equals(contentType.getIdentifier());
    }

    /** The filter of a where clause for one event type; everything passes when there is none. */
    private static Predicate<IItem> filterFor(Where where, List<FieldReader> fields, String typeId, Boolean includeSensitive,
            Where.Joins joins) {
        if (where == null) {
            return item -> true;
        }
        return where.bind(name -> {
            String wanted = name.equals("thread") && findReader(fields, "thread") == null ? "eventThread" : name;
            FieldReader reader = findReader(fields, wanted);
            if (reader == null) {
                List<String> names = new ArrayList<>();
                for (FieldReader candidate : fields) {
                    names.add(candidate.name);
                }
                throw new QueryException("Unknown field in where: " + name + " (fields: " + String.join(", ", names) + ")");
            }
            if (SensitiveValues.withhold(typeId, reader.name, includeSensitive)) {
                throw new QueryException("Field is sensitive; pass includeSensitive=true to filter on it: " + reader.name);
            }
            return new Where.Access(reader.name, reader::read);
        }, value -> renderValue(value, 1), joins);
    }

    /**
     * The semi-join of a where clause: the keys of a field in the events of another type. A thread is keyed by its thread
     * id, because its name is a label of a chunk that a pool reuses; any other value by its text. The keys of one
     * {@code in events(...)} are computed once per query.
     */
    private static final class JoinResolver implements Where.Joins {
        private final IItemCollection recording;
        private final Boolean includeSensitive;
        private final Map<Object, Set<String>> cache = new IdentityHashMap<>();

        private JoinResolver(IItemCollection recording, Boolean includeSensitive) {
            this.recording = recording;
            this.includeSensitive = includeSensitive;
        }

        @Override
        public Set<String> keys(Object token, String type, Where condition, String field) {
            Set<String> known = cache.get(token);
            if (known == null) {
                known = compute(type, condition, field);
                cache.put(token, known);
            }
            return known;
        }

        private Set<String> compute(String type, Where condition, String field) {
            Set<String> keys = new HashSet<>();
            for (IItemIterable iterable : ofType(recording, type)) {
                IType<IItem> itemType = iterable.getType();
                List<FieldReader> fields = readers(itemType);
                String typeId = itemType == null || itemType.getIdentifier() == null ? type : itemType.getIdentifier();
                Predicate<IItem> filter = filterFor(condition, fields, typeId, includeSensitive, this);
                String wanted = field.equals("thread") && findReader(fields, "thread") == null ? "eventThread" : field;
                FieldReader reader = findReader(fields, wanted);
                if (reader == null) {
                    throw new QueryException("Unknown field in where: " + field + " is not a field of " + type);
                }
                if (SensitiveValues.withhold(typeId, reader.name, includeSensitive)) {
                    throw new QueryException("Field is sensitive; pass includeSensitive=true to filter on it: " + reader.name);
                }
                for (IItem item : iterable) {
                    if (!filter.test(item)) {
                        continue;
                    }
                    Object value = reader.read(item);
                    if (value != null) {
                        keys.add(key(value));
                    }
                }
            }
            return keys;
        }

        @Override
        public String key(Object value) {
            if (value instanceof IMCThread thread) {
                return thread.getThreadId() != null ? "thread#" + thread.getThreadId() : "name#" + thread.getThreadName();
            }
            return String.valueOf(renderValue(value, 1));
        }
    }

    private static Set<String> numericContentIds() {
        Set<String> ids = new HashSet<>();
        addContentId(ids, UnitLookup.NUMBER);
        addContentId(ids, UnitLookup.TIMESPAN);
        addContentId(ids, UnitLookup.TIMESTAMP);
        addContentId(ids, UnitLookup.MEMORY);
        addContentId(ids, UnitLookup.PERCENTAGE);
        addContentId(ids, UnitLookup.FREQUENCY);
        addContentId(ids, UnitLookup.ADDRESS);
        addContentId(ids, UnitLookup.RAW_NUMBER);
        addContentId(ids, UnitLookup.RAW_LONG);
        addContentId(ids, UnitLookup.COUNT);
        addContentId(ids, UnitLookup.INDEX);
        addContentId(ids, UnitLookup.IDENTIFIER);
        return Set.copyOf(ids);
    }

    private static void addContentId(Set<String> ids, ContentType<?> contentType) {
        if (contentType != null && contentType.getIdentifier() != null) {
            ids.add(contentType.getIdentifier());
        }
    }

    public static final class QueryException extends RuntimeException {

        public QueryException(String message) {
            super(message);
        }

        public QueryException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private enum GroupMode {
        ALL,
        STACK,
        THREAD,
        FIELD,
        PACKAGE
    }

    private static final class FieldReader {
        private final String name;
        private final IMemberAccessor<Object, IItem> accessor;
        private final ContentType<?> contentType;

        private FieldReader(String name, IMemberAccessor<Object, IItem> accessor, ContentType<?> contentType) {
            this.name = name;
            this.accessor = accessor;
            this.contentType = contentType;
        }

        private Object read(IItem item) {
            return accessor.getMember(item);
        }
    }

    private static final class Group {
        private final String key;
        private long count;
        private final List<Double> weights = new ArrayList<>();

        private Group(String key) {
            this.key = key;
        }
    }

    private static final class Bucket {
        private long count;
        private double sum;
        private final List<Double> values = new ArrayList<>();
    }
}
