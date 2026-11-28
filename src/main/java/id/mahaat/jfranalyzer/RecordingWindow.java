package id.mahaat.jfranalyzer;

import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.common.item.IItemFilter;
import org.openjdk.jmc.common.item.ItemFilters;
import org.openjdk.jmc.common.unit.IQuantity;
import org.openjdk.jmc.common.unit.UnitLookup;
import org.openjdk.jmc.flightrecorder.JfrAttributes;

/**
 * Keeps events whose start time falls inside an inclusive epoch-millis window.
 */
public final class RecordingWindow {

    private RecordingWindow() {
    }

    public static void validate(Long fromMillis, Long toMillis) throws RecordingProblem {
        if (fromMillis != null && toMillis != null && fromMillis.longValue() > toMillis.longValue()) {
            throw new RecordingProblem("fromMillis is after toMillis");
        }
    }

    public static IItemCollection apply(IItemCollection items, Long fromMillis, Long toMillis) throws RecordingProblem {
        validate(fromMillis, toMillis);
        if (items == null || (fromMillis == null && toMillis == null)) {
            return items;
        }
        IItemFilter filter = null;
        if (fromMillis != null) {
            IQuantity from = UnitLookup.EPOCH_MS.quantity(fromMillis.longValue());
            filter = ItemFilters.moreOrEqual(JfrAttributes.START_TIME, from);
        }
        if (toMillis != null) {
            IQuantity to = UnitLookup.EPOCH_MS.quantity(toMillis.longValue());
            IItemFilter upper = ItemFilters.lessOrEqual(JfrAttributes.START_TIME, to);
            filter = filter == null ? upper : ItemFilters.and(filter, upper);
        }
        return items.apply(filter);
    }
}
