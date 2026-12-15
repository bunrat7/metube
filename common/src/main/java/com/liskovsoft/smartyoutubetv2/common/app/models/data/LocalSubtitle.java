package com.liskovsoft.smartyoutubetv2.common.app.models.data;

import androidx.annotation.Nullable;

/**
 * A subtitle track stored beside a downloaded video (issue #55): a WebVTT sidecar the player
 * merges into the local file, labelled with the language/name chosen at download time.
 */
public final class LocalSubtitle {
    public final String filePath;
    public final String languageCode;
    public final String label;

    public LocalSubtitle(String filePath, @Nullable String languageCode, @Nullable String label) {
        this.filePath = filePath;
        this.languageCode = languageCode != null ? languageCode : "";
        this.label = label != null ? label : this.languageCode;
    }
}
