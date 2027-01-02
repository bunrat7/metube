package com.newtube.mobile.ui.common;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.FormatItem;
import com.liskovsoft.smartyoutubetv2.common.exoplayer.selector.track.SubtitleTrack;
import com.newtube.mobile.prefs.MeTubePrefs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Shared subtitle ordering for the player caption sheet and the download sheet.
 *
 * <p>Rules: real (manual) subtitles always sort above automatic and translated tracks,
 * regardless of language. Within a group the app language comes first, then the optional list
 * of other preferred languages, then the remaining languages in their source order. The sort is
 * stable so equal-priority tracks keep the order the server returned them in.</p>
 */
public final class SubtitlePriority {
    public static final int RANK_OTHER = 1000;
    private static final int GROUP_REAL = 0;
    private static final int GROUP_AUTO = 1;
    private static final int GROUP_TRANSLATED = 2;

    private SubtitlePriority() {
    }

    /** Names/codes a language setting can match ("en", "es", "Spanish", "es-ES"...). */
    public static List<String> languageNames(@Nullable String language) {
        List<String> names = new ArrayList<>();
        if (language == null) {
            return names;
        }
        String trimmed = language.trim();
        if (trimmed.isEmpty()) {
            return names;
        }
        names.add(trimmed);
        String tag = trimmed.replace('_', '-');
        try {
            Locale locale = Locale.forLanguageTag(tag);
            if (!locale.getLanguage().isEmpty()) {
                names.add(locale.getLanguage());
                names.add(locale.getDisplayLanguage(locale));
                names.add(locale.getDisplayLanguage(Locale.ENGLISH));
                names.add(locale.getDisplayLanguage(Locale.getDefault()));
            }
        } catch (RuntimeException ignored) {
            // A user-entered display name ("Spanish") isn't a BCP-47 tag; the literal check
            // already covers it.
        }
        return names;
    }

    /** "English (auto-generated)" -> "English"; falls back to the language code when empty. */
    public static String baseLanguage(@Nullable String label, @Nullable String languageCode) {
        String base = label != null ? SubtitleTrack.stripMarkers(label).trim() : "";
        if (!base.isEmpty()) {
            int cut = base.length();
            int paren = base.indexOf(" (");
            if (paren > 0 && paren < cut) {
                cut = paren;
            }
            int dash = base.indexOf(" - ");
            if (dash > 0 && dash < cut) {
                cut = dash;
            }
            base = base.substring(0, cut).trim();
        }
        if (base.isEmpty() && languageCode != null) {
            base = languageCode.trim();
        }
        return base;
    }

    public static boolean matchesLanguage(@Nullable String baseLanguage, @Nullable String languageCode,
                                          @Nullable String setting) {
        String base = MeTubePrefs.foldText(baseLanguage);
        String code = MeTubePrefs.foldText(languageCode);
        if (base.isEmpty() && code.isEmpty()) {
            return false;
        }
        for (String name : languageNames(setting)) {
            String folded = MeTubePrefs.foldText(name);
            if (folded.isEmpty()) {
                continue;
            }
            if (!base.isEmpty() && (base.equals(folded) || base.startsWith(folded + " "))) {
                return true;
            }
            if (!code.isEmpty() && code.equals(folded)) {
                return true;
            }
        }
        return false;
    }

    /** Returns the raw language code when a locale was given, else the token itself. */
    public static String languageKey(@Nullable String setting) {
        if (setting == null) {
            return "";
        }
        String trimmed = setting.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        try {
            Locale locale = Locale.forLanguageTag(trimmed.replace('_', '-'));
            if (!locale.getLanguage().isEmpty()) {
                return locale.getLanguage();
            }
        } catch (RuntimeException ignored) {
            // Not a BCP-47 tag; store the literal token.
        }
        return trimmed;
    }

    public static int languageRank(@Nullable String baseLanguage, @Nullable String languageCode,
                                   @Nullable Locale appLocale, boolean preferOther,
                                   @Nullable List<String> preferredOthers) {
        if (appLocale != null) {
            if (matchesLanguage(baseLanguage, languageCode, appLocale.toLanguageTag())
                    || matchesLanguage(baseLanguage, languageCode, appLocale.getLanguage())
                    || matchesLanguage(baseLanguage, languageCode, appLocale.getDisplayLanguage(appLocale))
                    || matchesLanguage(baseLanguage, languageCode, appLocale.getDisplayLanguage(Locale.ENGLISH))) {
                return 0;
            }
        }
        if (preferOther && preferredOthers != null) {
            for (int i = 0; i < preferredOthers.size(); i++) {
                if (matchesLanguage(baseLanguage, languageCode, preferredOthers.get(i))) {
                    return i + 1;
                }
            }
        }
        return RANK_OTHER;
    }

    public static boolean isTranslated(@Nullable MediaSubtitle subtitle) {
        if (subtitle == null) {
            return false;
        }
        String name = subtitle.getName() != null ? subtitle.getName().toLowerCase(Locale.ROOT) : "";
        String vssId = subtitle.getVssId() != null ? subtitle.getVssId().toLowerCase(Locale.ROOT) : "";
        String baseUrl = subtitle.getBaseUrl() != null ? subtitle.getBaseUrl() : "";
        return name.contains("auto-translated") || name.contains("auto translated")
                || vssId.startsWith("t.") || baseUrl.contains("tlang=");
    }

    public static boolean isAuto(@Nullable MediaSubtitle subtitle) {
        if (subtitle == null) {
            return false;
        }
        String type = subtitle.getType() != null ? subtitle.getType().toLowerCase(Locale.ROOT) : "";
        String name = subtitle.getName() != null ? subtitle.getName().toLowerCase(Locale.ROOT) : "";
        String vssId = subtitle.getVssId() != null ? subtitle.getVssId().toLowerCase(Locale.ROOT) : "";
        return "asr".equals(type) || vssId.startsWith("a.")
                || name.contains("auto-generated") || name.contains("auto generated")
                || name.endsWith("*");
    }

    public static boolean isReal(@Nullable MediaSubtitle subtitle) {
        return subtitle != null && !isTranslated(subtitle) && !isAuto(subtitle);
    }

    public static int groupRank(@Nullable MediaSubtitle subtitle) {
        if (isTranslated(subtitle)) {
            return GROUP_TRANSLATED;
        }
        if (isAuto(subtitle)) {
            return GROUP_AUTO;
        }
        return GROUP_REAL;
    }

    public static String label(@Nullable MediaSubtitle subtitle) {
        if (subtitle == null) {
            return "";
        }
        String name = subtitle.getName() != null ? SubtitleTrack.stripMarkers(subtitle.getName()).trim() : "";
        return name.isEmpty() ? (subtitle.getLanguageCode() != null ? subtitle.getLanguageCode() : "") : name;
    }

    public static String baseLanguage(@Nullable MediaSubtitle subtitle) {
        if (subtitle == null) {
            return "";
        }
        return baseLanguage(SubtitleTrack.stripMarkers(subtitle.getName()), subtitle.getLanguageCode());
    }

    public static int languageRank(@Nullable MediaSubtitle subtitle, @Nullable Locale appLocale,
                                   boolean preferOther, @Nullable List<String> preferredOthers) {
        if (subtitle == null) {
            return RANK_OTHER;
        }
        return languageRank(baseLanguage(subtitle), subtitle.getLanguageCode(), appLocale,
                preferOther, preferredOthers);
    }

    /** Configured subtitle languages for downloads; unset defaults to the app language only. */
    public static List<String> downloadLanguageCodes(@Nullable MeTubePrefs prefs,
                                                     @Nullable Locale appLocale) {
        if (prefs != null && prefs.hasExplicitDownloadSubtitleLanguages()) {
            return prefs.getDownloadSubtitleLanguages();
        }
        List<String> defaults = new ArrayList<>();
        Locale locale = appLocale != null ? appLocale : Locale.getDefault();
        String code = languageKey(locale.getLanguage());
        if (!code.isEmpty()) {
            defaults.add(code);
        }
        return defaults;
    }

    /**
     * Downloadable tracks (manual and auto-generated, never translated) limited to the allowed
     * languages. Ordered by configured language first (app language leads), then manual before
     * auto-generated within the same language, so "English" always outranks
     * "English (auto-generated)". Stable for equal ranks.
     */
    public static List<MediaSubtitle> downloadableSubtitles(@Nullable List<MediaSubtitle> input,
                                                             @Nullable List<String> allowedLanguages,
                                                             @Nullable Locale appLocale) {
        List<MediaSubtitle> matches = new ArrayList<>();
        if (input == null || allowedLanguages == null || allowedLanguages.isEmpty()) {
            return matches;
        }
        for (MediaSubtitle subtitle : input) {
            if (subtitle == null || subtitle.getBaseUrl() == null
                    || subtitle.getBaseUrl().contains("tlang=")
                    || isTranslated(subtitle)) {
                continue;
            }
            if (matchesAllowedLanguage(subtitle, allowedLanguages)) {
                matches.add(subtitle);
            }
        }
        List<RankedSubtitle> ranked = new ArrayList<>();
        for (int i = 0; i < matches.size(); i++) {
            MediaSubtitle subtitle = matches.get(i);
            RankedSubtitle item = new RankedSubtitle();
            item.subtitle = subtitle;
            item.group = groupRank(subtitle);
            item.language = downloadLanguageRank(subtitle, allowedLanguages, appLocale);
            ranked.add(item);
        }
        Collections.sort(ranked, new Comparator<RankedSubtitle>() {
            @Override
            public int compare(RankedSubtitle a, RankedSubtitle b) {
                int language = Integer.compare(a.language, b.language);
                return language != 0 ? language : Integer.compare(a.group, b.group);
            }
        });
        List<MediaSubtitle> result = new ArrayList<>(ranked.size());
        for (RankedSubtitle item : ranked) {
            result.add(item.subtitle);
        }
        return result;
    }

    private static int downloadLanguageRank(@Nullable MediaSubtitle subtitle,
                                            @Nullable List<String> allowedLanguages,
                                            @Nullable Locale appLocale) {
        if (subtitle == null || allowedLanguages == null) {
            return RANK_OTHER;
        }
        String base = baseLanguage(subtitle);
        String code = subtitle.getLanguageCode();
        if (appLocale != null && (matchesLanguage(base, code, appLocale.toLanguageTag())
                || matchesLanguage(base, code, appLocale.getLanguage()))) {
            return 0;
        }
        for (int i = 0; i < allowedLanguages.size(); i++) {
            if (matchesLanguage(base, code, allowedLanguages.get(i))) {
                return i + 1;
            }
        }
        return RANK_OTHER;
    }

    private static boolean matchesAllowedLanguage(@Nullable MediaSubtitle subtitle,
                                                  @Nullable List<String> allowedLanguages) {
        if (subtitle == null || allowedLanguages == null) {
            return false;
        }
        String base = baseLanguage(subtitle);
        String code = subtitle.getLanguageCode();
        for (String allowed : allowedLanguages) {
            if (matchesLanguage(base, code, allowed)) {
                return true;
            }
        }
        return false;
    }

    /** Distinct language groups in a sorted download list, preserving their order. */
    public static List<String> distinctLanguages(@Nullable List<MediaSubtitle> subtitles) {
        Map<String, Boolean> seen = new LinkedHashMap<>();
        if (subtitles != null) {
            for (MediaSubtitle subtitle : subtitles) {
                if (subtitle == null) {
                    continue;
                }
                String key = languageKey(firstNonEmpty(subtitle.getLanguageCode(), baseLanguage(subtitle)));
                if (!key.isEmpty()) {
                    seen.put(key, Boolean.TRUE);
                }
            }
        }
        return new ArrayList<>(seen.keySet());
    }

    private static String firstNonEmpty(@Nullable String first, @Nullable String second) {
        if (first != null && !first.trim().isEmpty()) {
            return first.trim();
        }
        return second != null ? second.trim() : "";
    }

    /** Real tracks first, then app language, then preferred others; stable for ties. */
    public static List<MediaSubtitle> sortSubtitleOptions(@Nullable List<MediaSubtitle> input,
                                                          @Nullable Locale appLocale,
                                                          boolean preferOther,
                                                          @Nullable List<String> preferredOthers) {
        List<MediaSubtitle> sorted = new ArrayList<>();
        if (input == null) {
            return sorted;
        }
        List<RankedSubtitle> ranked = new ArrayList<>();
        for (MediaSubtitle subtitle : input) {
            if (subtitle != null) {
                RankedSubtitle item = new RankedSubtitle();
                item.subtitle = subtitle;
                item.group = groupRank(subtitle);
                item.language = languageRank(subtitle, appLocale, preferOther, preferredOthers);
                ranked.add(item);
            }
        }
        // Group and language ranks are computed once per track, not once per comparison: the
        // language matching expands locales and display names, which dominated large lists.
        Collections.sort(ranked, new Comparator<RankedSubtitle>() {
            @Override
            public int compare(RankedSubtitle a, RankedSubtitle b) {
                int group = Integer.compare(a.group, b.group);
                return group != 0 ? group : Integer.compare(a.language, b.language);
            }
        });
        for (RankedSubtitle item : ranked) {
            sorted.add(item.subtitle);
        }
        return sorted;
    }

    private static final class RankedSubtitle {
        MediaSubtitle subtitle;
        int group;
        int language;
    }

    public static int groupRank(@Nullable FormatItem item) {
        if (item == null) {
            return GROUP_REAL;
        }
        if (item.getLanguage() != null && SubtitleTrack.isTranslated(item.getLanguage())) {
            return GROUP_TRANSLATED;
        }
        if (item.getLanguage() != null && SubtitleTrack.isAuto(item.getLanguage())) {
            return GROUP_AUTO;
        }
        return GROUP_REAL;
    }

    public static int languageRank(@Nullable FormatItem item, @Nullable Locale appLocale,
                                   boolean preferOther, @Nullable List<String> preferredOthers) {
        if (item == null) {
            return RANK_OTHER;
        }
        String base = baseLanguage(item.getLanguage(), null);
        return languageRank(base, null, appLocale, preferOther, preferredOthers);
    }

    /** App-language display name for a stored language token, falling back to the token. */
    public static String displayLanguageName(@Nullable String language, @Nullable Locale appLocale) {
        if (language == null) {
            return "";
        }
        String trimmed = language.trim();
        if (trimmed.isEmpty()) {
            return "";
        }
        Locale locale = Locale.forLanguageTag(trimmed.replace('_', '-'));
        Locale display = appLocale != null ? appLocale : Locale.getDefault();
        if (!locale.getLanguage().isEmpty()) {
            String name = locale.getDisplayLanguage(display);
            if (name != null && !name.isEmpty()) {
                return name;
            }
        }
        return trimmed;
    }

    /** Language codes available on the device, one per language, sorted by display name. */
    public static List<String> availableLanguageCodes(@Nullable Locale appLocale) {
        Map<String, String> byCode = new LinkedHashMap<>();
        for (Locale locale : Locale.getAvailableLocales()) {
            String code = locale.getLanguage();
            if (code == null || code.isEmpty() || "und".equals(code)) {
                continue;
            }
            if (!byCode.containsKey(code)) {
                byCode.put(code, displayLanguageName(code, appLocale));
            }
        }
        List<String> codes = new ArrayList<>(byCode.keySet());
        final Locale display = appLocale != null ? appLocale : Locale.getDefault();
        Collections.sort(codes, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return MeTubePrefs.foldText(displayLanguageName(a, display))
                        .compareTo(MeTubePrefs.foldText(displayLanguageName(b, display)));
            }
        });
        return codes;
    }
}
