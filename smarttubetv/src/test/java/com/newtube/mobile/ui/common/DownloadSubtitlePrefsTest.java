package com.newtube.mobile.ui.common;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.Context;

import com.newtube.mobile.prefs.MeTubePrefs;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.ConscryptMode;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.Locale;

/** The download subtitle language preference: unset means app language, empty means none. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, manifest = Config.NONE, application = Application.class)
@ConscryptMode(ConscryptMode.Mode.OFF)
public class DownloadSubtitlePrefsTest {
    @Test
    public void unsetExplicitAndResetDownloadLanguages() throws Exception {
        Context context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("metube_prefs", Context.MODE_PRIVATE).edit().clear().commit();
        Field instance = MeTubePrefs.class.getDeclaredField("sInstance");
        instance.setAccessible(true);
        instance.set(null, null);
        try {
            MeTubePrefs prefs = MeTubePrefs.instance(context);
            Locale english = Locale.ENGLISH;
            Locale spanish = Locale.forLanguageTag("es");

            assertFalse(prefs.hasExplicitDownloadSubtitleLanguages());
            assertEquals(Collections.singletonList("en"),
                    SubtitlePriority.downloadLanguageCodes(prefs, english));
            assertEquals(Collections.singletonList("es"),
                    SubtitlePriority.downloadLanguageCodes(prefs, spanish));

            prefs.setDownloadSubtitleLanguages(Arrays.asList("es", "fr"));
            assertTrue(prefs.hasExplicitDownloadSubtitleLanguages());
            assertEquals(Arrays.asList("es", "fr"),
                    SubtitlePriority.downloadLanguageCodes(prefs, english));

            prefs.setDownloadSubtitleLanguages(Collections.emptyList());
            assertTrue(prefs.hasExplicitDownloadSubtitleLanguages());
            assertTrue(SubtitlePriority.downloadLanguageCodes(prefs, english).isEmpty());

            prefs.resetDownloadSubtitleLanguages();
            assertFalse(prefs.hasExplicitDownloadSubtitleLanguages());
            assertEquals(Collections.singletonList("en"),
                    SubtitlePriority.downloadLanguageCodes(prefs, english));
        } finally {
            instance.set(null, null);
        }
    }
}
