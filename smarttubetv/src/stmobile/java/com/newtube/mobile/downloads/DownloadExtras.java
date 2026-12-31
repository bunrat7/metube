package com.newtube.mobile.downloads;

import androidx.annotation.Nullable;

import com.liskovsoft.mediaserviceinterfaces.data.CommentItem;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The offline details of a download (issue #199): the counts, description and a handful of
 * comments captured while the video could still be asked about, saved as one JSON sidecar beside
 * the download.
 *
 * <p>Every field is optional: the feature is off by default and each row only stores what its
 * Settings toggle asked for. A null sidecar (or an unreadable one) simply leaves the watch page
 * on what the card itself carries.</p>
 */
public final class DownloadExtras {
    @Nullable public String author;
    @Nullable public String viewCount;
    @Nullable public String publishedRelativeDate;
    @Nullable public String description;
    @Nullable public String subscriberCount;
    @Nullable public String likeCount;
    @Nullable public String dislikeCount;
    @Nullable public String commentsCount;
    @Nullable public String channelIconPath;
    public long updatedAt;
    public final List<Comment> comments = new ArrayList<>();

    /** Whether there is anything worth storing/displaying at all. */
    public boolean isEmpty() {
        return viewCount == null && description == null && subscriberCount == null
                && likeCount == null && dislikeCount == null
                && (commentsCount == null || comments.isEmpty())
                && channelIconPath == null;
    }

    public List<CommentItem> commentItems() {
        return new ArrayList<>(comments);
    }

    public JSONObject toJson() throws JSONException {
        JSONObject json = new JSONObject();
        json.putOpt("author", author);
        json.putOpt("viewCount", viewCount);
        json.putOpt("publishedRelativeDate", publishedRelativeDate);
        json.putOpt("description", description);
        json.putOpt("subscriberCount", subscriberCount);
        json.putOpt("likeCount", likeCount);
        json.putOpt("dislikeCount", dislikeCount);
        json.putOpt("commentsCount", commentsCount);
        json.putOpt("channelIconPath", channelIconPath);
        json.put("updatedAt", updatedAt);
        JSONArray array = new JSONArray();
        for (Comment comment : comments) {
            array.put(comment.toJson());
        }
        json.put("comments", array);
        return json;
    }

    public static DownloadExtras fromJson(JSONObject json) {
        DownloadExtras extras = new DownloadExtras();
        extras.author = optString(json, "author");
        extras.viewCount = optString(json, "viewCount");
        extras.publishedRelativeDate = optString(json, "publishedRelativeDate");
        extras.description = optString(json, "description");
        extras.subscriberCount = optString(json, "subscriberCount");
        extras.likeCount = optString(json, "likeCount");
        extras.dislikeCount = optString(json, "dislikeCount");
        extras.commentsCount = optString(json, "commentsCount");
        extras.channelIconPath = optString(json, "channelIconPath");
        extras.updatedAt = json.optLong("updatedAt", 0);
        JSONArray array = json.optJSONArray("comments");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) {
                    extras.comments.add(Comment.fromJson(item));
                }
            }
        }
        return extras;
    }

    /** Reads a sidecar; null when the file is missing or was written by a broken run. */
    @Nullable
    public static DownloadExtras read(@Nullable String path) {
        if (path == null) {
            return null;
        }
        return read(new File(path));
    }

    @Nullable
    public static DownloadExtras read(@Nullable File file) {
        if (file == null || !file.exists()) {
            return null;
        }
        try (InputStream in = new FileInputStream(file)) {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            return fromJson(new JSONObject(new String(out.toByteArray(), StandardCharsets.UTF_8)));
        } catch (IOException | JSONException | RuntimeException e) {
            return null;
        }
    }

    /** Writes the sidecar atomically (temp file + rename), returning its path or null. */
    @Nullable
    public String write(File file) {
        updatedAt = System.currentTimeMillis();
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(tmp), StandardCharsets.UTF_8)) {
            writer.write(toJson().toString());
        } catch (IOException | JSONException e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return null;
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
        return tmp.renameTo(file) ? file.getAbsolutePath() : null;
    }

    @Nullable
    private static String optString(JSONObject json, String key) {
        return json.isNull(key) ? null : json.optString(key, null);
    }

    /**
     * One comment, as much of it as makes sense without a network connection. The author photo
     * is deliberately never stored: downloaded comments show a generated gradient-letter avatar.
     * The id / nested action key let offline likes, replies and deletes be queued and uploaded
     * once a connection returns.
     */
    public static final class Comment implements CommentItem {
        @Nullable public final String id;
        @Nullable public final String authorName;
        @Nullable public final String message;
        @Nullable public final String publishedDate;
        @Nullable public final String likeCount;
        @Nullable public final String nestedCommentsKey;
        @Nullable public final String replyCount;
        public final boolean liked;
        @Nullable public final String pinnedLabel;

        public Comment(@Nullable String authorName, @Nullable String message,
                       @Nullable String publishedDate, @Nullable String likeCount) {
            this(null, authorName, message, publishedDate, likeCount, null, null, false, null);
        }

        public Comment(@Nullable String id, @Nullable String authorName, @Nullable String message,
                       @Nullable String publishedDate, @Nullable String likeCount,
                       @Nullable String nestedCommentsKey, @Nullable String replyCount,
                       boolean liked, @Nullable String pinnedLabel) {
            this.id = id;
            this.authorName = authorName;
            this.message = message;
            this.publishedDate = publishedDate;
            this.likeCount = likeCount;
            this.nestedCommentsKey = nestedCommentsKey;
            this.replyCount = replyCount;
            this.liked = liked;
            this.pinnedLabel = pinnedLabel;
        }

        public static Comment from(CommentItem item) {
            return new Comment(item.getId(), item.getAuthorName(), item.getMessage(),
                    item.getPublishedDate(), item.getLikeCount(), item.getNestedCommentsKey(),
                    item.getReplyCount(), item.isLiked(), item.getPinnedLabel());
        }

        @Override
        @Nullable
        public String getId() {
            return id;
        }

        @Override
        @Nullable
        public String getMessage() {
            return message;
        }

        @Override
        @Nullable
        public String getAuthorName() {
            return authorName;
        }

        @Override
        @Nullable
        public String getAuthorPhoto() {
            return null;
        }

        @Override
        @Nullable
        public String getPublishedDate() {
            return publishedDate;
        }

        @Override
        @Nullable
        public String getNestedCommentsKey() {
            return nestedCommentsKey;
        }

        @Override
        public boolean isLiked() {
            return liked;
        }

        @Override
        @Nullable
        public String getLikeCount() {
            return likeCount;
        }

        @Override
        @Nullable
        public String getReplyCount() {
            return replyCount;
        }

        @Override
        @Nullable
        public String getPinnedLabel() {
            return pinnedLabel;
        }

        @Override
        public boolean isEmpty() {
            return message == null && authorName == null;
        }

        public JSONObject toJson() throws JSONException {
            JSONObject json = new JSONObject();
            json.putOpt("id", id);
            json.putOpt("authorName", authorName);
            json.putOpt("message", message);
            json.putOpt("publishedDate", publishedDate);
            json.putOpt("likeCount", likeCount);
            json.putOpt("nestedCommentsKey", nestedCommentsKey);
            json.putOpt("replyCount", replyCount);
            if (liked) {
                json.put("liked", true);
            }
            json.putOpt("pinnedLabel", pinnedLabel);
            return json;
        }

        public static Comment fromJson(JSONObject json) {
            return new Comment(optString(json, "id"), optString(json, "authorName"),
                    optString(json, "message"), optString(json, "publishedDate"),
                    optString(json, "likeCount"), optString(json, "nestedCommentsKey"),
                    optString(json, "replyCount"), json.optBoolean("liked", false),
                    optString(json, "pinnedLabel"));
        }
    }
}
