package jp.nico.client;

import com.grack.nanojson.JsonObject;
import com.grack.nanojson.JsonArray;
import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;

import java.io.IOException;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

final class NicoPageParser {
    private static final Pattern VIDEO_ID = Pattern.compile("(?:[a-z]{2})?[0-9]{1,20}");

    record VideoRow(String id, String title, String author, String image, long duration, long views, long postedAt) {}
    record ListPage(List<VideoRow> videos, boolean hasNext) {}
    record WatchInfo(VideoRow video, String description, String authorImage, String authorId, boolean channel,
                     long likeCount, Boolean liked, String genre, List<String> tags) {}
    record GenreRow(String id, String label) {}
    record RankingPage(List<VideoRow> videos, List<GenreRow> genres) {}

    static JsonObject response(String html) throws IOException {
        Element meta = Jsoup.parse(html).selectFirst("meta[name=server-response]");
        if (meta == null || !meta.hasAttr("content")) {
            throw new IOException("Niconico bootstrap data is missing");
        }
        try {
            return JsonParser.object().from(meta.attr("content"))
                    .getObject("data").getObject("response");
        } catch (JsonParserException e) {
            throw new IOException("Malformed Niconico bootstrap data", e);
        }
    }

    static ListPage list(String html, String queryKey) throws IOException {
        return listData(response(html).getObject(queryKey).getObject("data"));
    }

    static RankingPage ranking(String html) throws IOException {
        JsonObject response = response(html);
        ListPage page = listData(response.getObject("$getTeibanRanking").getObject("data"));
        List<GenreRow> genres = new ArrayList<>();
        for (Object value : response.getObject("$getTeibanRankingFeaturedKeys")
                .getObject("data").getArray("items")) {
            if (!(value instanceof JsonObject item) || !item.getBoolean("isEnabled")) continue;
            String id = item.getBoolean("isTopLevel") ? "all" : item.getString("featuredKey", "");
            String label = item.getString("label", "");
            if (!id.isBlank() && !label.isBlank()) genres.add(new GenreRow(id, label));
        }
        return new RankingPage(page.videos(), genres);
    }

    private static ListPage listData(JsonObject data) throws IOException {
        if (!data.has("items")) {
            throw new IOException("Niconico video list is missing");
        }
        return new ListPage(videoRows(data.getArray("items"), null), data.getBoolean("hasNext"));
    }

    static List<VideoRow> recommendations(String json, String currentId) throws IOException {
        try {
            JsonObject data = JsonParser.object().from(json).getObject("data");
            if (!data.has("items")) throw new IOException("Niconico recommendation list is missing");
            return videoRows(data.getArray("items"), currentId);
        } catch (JsonParserException e) {
            throw new IOException("Malformed Niconico recommendations", e);
        }
    }

    private static List<VideoRow> videoRows(JsonArray items, String currentId) {
        Map<String, VideoRow> videos = new LinkedHashMap<>();
        for (Object value : items) {
            if (!(value instanceof JsonObject item)) continue;
            if (currentId != null) {
                if (!"video".equals(item.getString("contentType"))) continue;
                item = item.getObject("content");
            }
            VideoRow row = videoRow(item);
            if (row != null && !row.id().equals(currentId)) videos.putIfAbsent(row.id(), row);
        }
        return new ArrayList<>(videos.values());
    }

    static ListPage likedVideos(JsonObject data, int page, int size) throws IOException {
        if (!data.has("items")) throw new IOException("Niconico liked video list is missing");
        JsonArray items = data.getArray("items");
        Map<String, VideoRow> videos = new LinkedHashMap<>();
        for (Object value : items) {
            if (!(value instanceof JsonObject item)) continue;
            JsonObject content = item.getObject("video");
            VideoRow row = videoRow(content.isEmpty() ? item : content);
            if (row != null) videos.putIfAbsent(row.id(), row);
        }
        long total = data.getLong("totalCount", -1);
        boolean more = !items.isEmpty() && (data.has("hasNext") ? data.getBoolean("hasNext")
                : total >= 0 ? (long) page * size < total : items.size() >= size);
        return new ListPage(new ArrayList<>(videos.values()), more);
    }

    static long latestLikedAt(JsonObject data) {
        long latest = 0;
        for (Object value : data.getArray("items")) {
            if (!(value instanceof JsonObject item)) continue;
            long seconds = parsePostedAt(firstText(item, "likedAt", "createdAt", "addedAt"));
            if (seconds > 0) latest = Math.max(latest, seconds * 1000);
        }
        return latest;
    }

    private static VideoRow videoRow(JsonObject item) {
        String id = item.getString("id", "");
        if (!VIDEO_ID.matcher(id).matches()) return null;
        JsonObject owner = item.getObject("owner");
        String name = owner.getString("name", owner.getObject("user").getString("nickname", ""));
        return new VideoRow(id, item.getString("title", id), name,
                firstText(item.getObject("thumbnail"), "largeUrl", "listingUrl", "url", "nHdUrl"),
                item.getLong("duration", -1), item.getObject("count").getLong("view", -1),
                parsePostedAt(item.getString("registeredAt", "")));
    }

    static WatchInfo watchInfo(JsonObject data, String requestedId) throws IOException {
        JsonObject video = data.getObject("video");
        if (!video.has("title")) {
            throw new IOException("Niconico video metadata is missing");
        }
        String id = video.getString("id", requestedId);
        if (!VIDEO_ID.matcher(id).matches()) id = requestedId;
        JsonObject profile = data.getObject("metadata").getObject("jsonLd").getObject("owner");
        boolean channel = "channel".equals(profile.getString("type"))
                || video.getBoolean("isChannelVideo");
        JsonObject legacy = data.getObject(channel ? "channel" : "owner");
        String owner = profile.getString("name", "");
        if (owner.isBlank()) owner = firstText(legacy, "nickname", "name");
        Object idValue = profile.get("id");
        if (idValue == null) idValue = legacy.get("id");
        String authorId = idValue == null ? "" : idValue.toString();
        return new WatchInfo(new VideoRow(
                id, video.getString("title", id), owner,
                firstText(video.getObject("thumbnail"), "large", "player", "middle", "normal", "ogp"),
                video.getLong("duration", -1), video.getObject("count").getLong("view", -1),
                parsePostedAt(video.getString("registeredAt", ""))),
                video.getString("description", ""), profile.getString("iconUrl", ""), authorId, channel,
                video.getObject("count").getLong("like", -1), watchLiked(data, video),
                firstText(data.getObject("genre"), "label", "name"), watchTags(data));
    }

    private static List<String> watchTags(JsonObject data) {
        JsonArray items = data.getObject("tags").getArray("items");
        if (items.isEmpty()) items = data.getObject("tag").getArray("items");
        var tags = new LinkedHashSet<String>();
        for (Object item : items) {
            if (!(item instanceof JsonObject tag)) continue;
            String name = tag.getString("name", "").trim();
            if (!name.isEmpty()) tags.add(name);
        }
        return new ArrayList<>(tags);
    }

    private static Boolean watchLiked(JsonObject data, JsonObject video) {
        Object liked = video.get("isLikedByViewer");
        if (liked instanceof Boolean flag) return flag;
        liked = data.getObject("viewer").getObject("like").get("isLiked");
        if (liked instanceof Boolean flag) return flag;
        liked = video.getObject("viewer").getObject("like").get("isLiked");
        return liked instanceof Boolean flag ? flag : null;
    }

    private static long parsePostedAt(String value) {
        try {
            return OffsetDateTime.parse(value).toEpochSecond();
        } catch (DateTimeParseException ignored) {
            return -1L;
        }
    }

    private static String firstText(JsonObject object, String... keys) {
        for (String key : keys) {
            String value = object.getString(key, "");
            if (!value.isBlank()) return value;
        }
        return "";
    }
}
