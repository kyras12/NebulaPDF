package nebulapdf;

import java.util.Locale;
import java.util.prefs.Preferences;

/** The user's choices, remembered between runs. */
final class Settings {
    private Settings() {}

    enum Appearance { DARK, LIGHT, SYSTEM }

    static final int[] AVATAR_COLORS = {0x6366F1, 0x0EA5E9, 0x10B981, 0xF59E0B, 0xEF4444, 0xEC4899, 0x8B5CF6, 0x64748B};

    static Appearance appearance = Appearance.DARK;
    static int accent = Theme.ACCENTS[0];
    static String language = "en";
    static String userName = "";
    static int avatarColor = AVATAR_COLORS[0];
    static boolean showRecent = true;

    private static Preferences prefs() {
        return Preferences.userRoot().node("nebulapdf");
    }

    static void load() {
        language = I18n.defaultLanguage();
        userName = defaultName();
        try {
            Preferences p = prefs();
            try {
                appearance = Appearance.valueOf(p.get("appearance", Appearance.DARK.name()));
            } catch (IllegalArgumentException e) {
                appearance = Appearance.DARK;
            }
            accent = p.getInt("accent", Theme.ACCENTS[0]);
            language = p.get("language", language);
            userName = p.get("userName", userName);
            avatarColor = p.getInt("avatarColor", AVATAR_COLORS[0]);
            showRecent = p.getBoolean("showRecent", true);
        } catch (Exception ignored) {
            // preferences unavailable: keep the defaults
        }
    }

    static void save() {
        try {
            Preferences p = prefs();
            p.put("appearance", appearance.name());
            p.putInt("accent", accent);
            p.put("language", language);
            p.put("userName", userName == null ? "" : userName);
            p.putInt("avatarColor", avatarColor);
            p.putBoolean("showRecent", showRecent);
        } catch (Exception ignored) {
            // preferences unavailable: the choice only lasts until the app closes
        }
    }

    /** The Windows account name with a capital first letter, e.g. "alex" becomes "Alex". */
    static String defaultName() {
        String n = System.getProperty("user.name", "").trim();
        if (n.isEmpty()) return "";
        return n.substring(0, 1).toUpperCase(Locale.ROOT) + n.substring(1);
    }
}
