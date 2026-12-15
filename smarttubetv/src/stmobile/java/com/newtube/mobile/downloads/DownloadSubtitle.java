package com.newtube.mobile.downloads;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.MediaSubtitle;

import org.json.JSONException;
import org.json.JSONObject;

/**
 * One subtitle track chosen in the download sheet (issue #55).
 *
 * <p>The language and display name are persisted; {@link #url} is the timedtext address of the
 * format answer that offered the track and is deliberately transient (it expires like the media
 * links). A job that outlives the process resolves it again from a fresh format info by matching
 * language and name. Once fetched, {@link #path} is the WebVTT sidecar next to the download.</p>
 */
public final class DownloadSubtitle {
    public final String languageCode;
    public final String name;
    public final String vssId;
    @Nullable public volatile String path;
    @Nullable public transient volatile String url;

    public DownloadSubtitle(String languageCode, String name, String vssId) {
        this.languageCode = languageCode != null ? languageCode : "";
        this.name = name != null ? name : this.languageCode;
        this.vssId = vssId != null ? vssId : "";
    }

    public static DownloadSubtitle from(MediaSubtitle subtitle) {
        DownloadSubtitle result = new DownloadSubtitle(
                subtitle.getLanguageCode(), subtitle.getName(), subtitle.getVssId());
        result.url = subtitle.getBaseUrl();
        return result;
    }

    /** The persisted identity: language plus display name is unique in a format answer. */
    public String key() {
        return languageCode + "|" + name;
    }

    public boolean matches(MediaSubtitle subtitle) {
        return subtitle != null && key().equals(
                (subtitle.getLanguageCode() != null ? subtitle.getLanguageCode() : "") + "|"
                        + (subtitle.getName() != null ? subtitle.getName() : ""));
    }

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.put("lang", languageCode);
        json.put("name", name);
        json.put("vssId", vssId);
        json.putOpt("path", path);
        return json;
    }

    public static DownloadSubtitle fromJson(JSONObject json) throws JSONException {
        DownloadSubtitle subtitle = new DownloadSubtitle(
                json.optString("lang", ""), json.optString("name", ""), json.optString("vssId", ""));
        subtitle.path = json.isNull("path") ? null : json.optString("path", null);
        return subtitle;
    }
}
