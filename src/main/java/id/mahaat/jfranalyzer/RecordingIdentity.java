package id.mahaat.jfranalyzer;

import java.util.ArrayList;
import java.util.List;

import org.openjdk.jmc.common.item.IAccessorKey;
import org.openjdk.jmc.common.item.IItem;
import org.openjdk.jmc.common.item.IItemCollection;
import org.openjdk.jmc.common.item.IItemIterable;
import org.openjdk.jmc.common.item.IMemberAccessor;
import org.openjdk.jmc.common.item.IType;

/**
 * user.home and user.name taken from {@code jdk.InitialSystemProperty}.
 * Missing events or fields yield an empty identity. Values are never logged.
 */
public final class RecordingIdentity {

    private static final String PROPERTY_TYPE = "jdk.InitialSystemProperty";

    private static final String ENVIRONMENT_TYPE = "jdk.InitialEnvironmentVariable";

    private static final String HOME_KEY = "user.home";

    private static final String NAME_KEY = "user.name";

    private static final int MAX_EMAILS = 32;

    private static final RecordingIdentity EMPTY = new RecordingIdentity(null, null, List.of());

    private final String home;

    private final String name;

    private final List<String> emails;

    private RecordingIdentity(String home, String name, List<String> emails) {
        this.home = home;
        this.name = name;
        this.emails = emails == null || emails.isEmpty() ? List.of() : List.copyOf(emails);
    }

    public static RecordingIdentity from(IItemCollection items) {
        if (items == null) {
            return EMPTY;
        }
        String home = null;
        String name = null;
        List<String> emails = new ArrayList<>();
        try {
            for (IItemIterable iterable : items) {
                if (iterable == null) {
                    continue;
                }
                IType<IItem> type = iterable.getType();
                if (type == null) {
                    continue;
                }
                String typeId = type.getIdentifier();
                boolean properties = PROPERTY_TYPE.equals(typeId);
                boolean environment = ENVIRONMENT_TYPE.equals(typeId);
                if (!properties && !environment) {
                    continue;
                }
                IMemberAccessor<Object, IItem> keyAccessor = accessor(type, "key");
                IMemberAccessor<Object, IItem> valueAccessor = accessor(type, "value");
                if (valueAccessor == null || (properties && keyAccessor == null)) {
                    continue;
                }
                for (IItem item : iterable) {
                    String value = text(valueAccessor, item);
                    if (value == null) {
                        continue;
                    }
                    if (properties) {
                        String key = text(keyAccessor, item);
                        if (HOME_KEY.equals(key) && home == null) {
                            home = value;
                        } else if (NAME_KEY.equals(key) && name == null) {
                            name = value;
                        }
                    }
                    addEmails(emails, value);
                }
            }
        } catch (RuntimeException ignored) {
            return identity(home, name, emails);
        }
        return identity(home, name, emails);
    }

    static RecordingIdentity of(String home, String name) {
        return of(home, name, List.of());
    }

    static RecordingIdentity of(String home, String name, List<String> emails) {
        return identity(emptyToNull(home), emptyToNull(name), emails);
    }

    String home() {
        return home;
    }

    String name() {
        return name;
    }

    List<String> emails() {
        return emails;
    }

    static List<String> propertyKeys(IItemCollection items) {
        List<String> keys = new ArrayList<>();
        if (items == null) {
            return keys;
        }
        try {
            for (IItemIterable iterable : items) {
                if (iterable == null) {
                    continue;
                }
                IType<IItem> type = iterable.getType();
                if (type == null || !PROPERTY_TYPE.equals(type.getIdentifier())) {
                    continue;
                }
                IMemberAccessor<Object, IItem> keyAccessor = accessor(type, "key");
                if (keyAccessor == null) {
                    return keys;
                }
                for (IItem item : iterable) {
                    String key = text(keyAccessor, item);
                    if (key != null) {
                        keys.add(key);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            return keys;
        }
        return keys;
    }

    private static RecordingIdentity identity(String home, String name, List<String> emails) {
        List<String> kept = emails == null ? List.of() : emails;
        if (home == null && name == null && kept.isEmpty()) {
            return EMPTY;
        }
        return new RecordingIdentity(home, name, kept);
    }

    private static void addEmails(List<String> emails, String value) {
        if (emails.size() >= MAX_EMAILS) {
            return;
        }
        for (String email : Redactor.emailsIn(value)) {
            if (!emails.contains(email)) {
                emails.add(email);
            }
            if (emails.size() >= MAX_EMAILS) {
                return;
            }
        }
    }

    private static String emptyToNull(String value) {
        if (value == null || value.isEmpty()) {
            return null;
        }
        return value;
    }

    @SuppressWarnings("unchecked")
    private static IMemberAccessor<Object, IItem> accessor(IType<IItem> type, String field) {
        if (type.getAccessorKeys() == null) {
            return null;
        }
        for (IAccessorKey<?> key : type.getAccessorKeys().keySet()) {
            if (key != null && field.equals(key.getIdentifier())) {
                return type.getAccessor((IAccessorKey<Object>) key);
            }
        }
        return null;
    }

    private static String text(IMemberAccessor<Object, IItem> accessor, IItem item) {
        if (accessor == null || item == null) {
            return null;
        }
        Object value = accessor.getMember(item);
        if (value instanceof String text && !text.isEmpty()) {
            return text;
        }
        return null;
    }
}
