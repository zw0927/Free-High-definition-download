package cn.dousave.app;

import java.net.URI;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Locale;
import java.util.UUID;
import org.json.JSONException;
import org.json.JSONObject;

public final class WeChatChannels {
    public static final String LOGIN_URL = "https://yuanbao.tencent.com/";
    public static final String PARSE_URL = LOGIN_URL + "api/weixin/get_parse_result";
    private static final String CHANNELS_ORIGIN = "https://channels.weixin.qq.com";
    private static final String FEED_PAGE = CHANNELS_ORIGIN + "/finder-preview/pages/feed";
    private static final String FEED_API = CHANNELS_ORIGIN + "/finder-preview/api/feed/get_feed_info";

    private WeChatChannels() {}

    public static boolean hasSession(String cookie) {
        return !cookieValue(cookie, "hy_user").isEmpty() && !cookieValue(cookie, "hy_token").isEmpty();
    }

    private static String cookieValue(String cookie, String name) {
        if (cookie == null || cookie.indexOf('\r') >= 0 || cookie.indexOf('\n') >= 0) {
            return "";
        }
        for (String item : cookie.split(";")) {
            String part = item.trim();
            if (part.startsWith(name + "=")) {
                return part.substring(name.length() + 1).trim();
            }
        }
        return "";
    }

    static VideoInfo resolve(HttpClient http, String shareUrl, String cookie) throws Exception {
        if (!hasSession(cookie)) {
            throw new IllegalArgumentException("请先使用「视频号登录」登录腾讯元宝");
        }
        String user = cookieValue(cookie, "hy_user");
        HashMap<String, String> headers = new HashMap<>();
        headers.put("Cookie", cookie);
        headers.put("Origin", "https://yuanbao.tencent.com");
        headers.put("Accept", "application/json");
        headers.put("X-Requested-With", "XMLHttpRequest");
        headers.put("X-ID", user);
        headers.put("T-UserId", user);
        headers.put("X-Token", cookieValue(cookie, "hy_token"));
        JSONObject request = new JSONObject().put("type", "video_channel_url").put("url", shareUrl).put("scene", 1);
        HttpClient.Response parsed = http.request(PARSE_URL, "POST", request.toString(), LOGIN_URL, headers, false);
        if (parsed.code == 401 || parsed.code == 403 || parsed.code >= 300 && parsed.code < 400) {
            throw new IllegalArgumentException("腾讯元宝登录已失效，请通过「视频号登录」重新登录");
        }
        if (parsed.code < 200 || parsed.code >= 300) {
            throw new IllegalArgumentException("腾讯元宝暂时无法解析此链接（HTTP " + parsed.code + "）");
        }
        JSONObject data = responseObject(parsed.body).optJSONObject("data");
        if (data == null) {
            throw new IllegalArgumentException("腾讯元宝没有返回视频号播放信息，请确认登录后重试");
        }
        String[] playback = playbackParameters(data.optString("playable_url"));
        JSONObject feedRequest = new JSONObject().put("baseReq", new JSONObject().put("generalToken", playback[0]))
            .put("exportId", playback[1]);
        HashMap<String, String> feedHeaders = new HashMap<>();
        feedHeaders.put("Origin", CHANNELS_ORIGIN);
        feedHeaders.put("Accept", "application/json");
        String referer = FEED_PAGE + "?entry_card_type=48&comment_scene=39&appid=0&entry_scene=0"
            + "&token=" + URLEncoder.encode(playback[0], "UTF-8") + "&eid=" + URLEncoder.encode(playback[1], "UTF-8");
        String requestId = Long.toHexString(System.currentTimeMillis() / 1000) + "-" + UUID.randomUUID().toString().substring(0, 8);
        String feedUrl = FEED_API + "?_rid=" + requestId + "&_pageUrl=" + URLEncoder.encode(FEED_PAGE, "UTF-8");
        HttpClient.Response feed = http.request(feedUrl, "POST", feedRequest.toString(), referer, feedHeaders, false);
        if (feed.code < 200 || feed.code >= 300) {
            throw new IllegalArgumentException("微信视频号暂时无法获取视频信息（HTTP " + feed.code + "）");
        }
        String id = URI.create(shareUrl).getPath().substring("/sph/".length());
        return parseFeed(responseObject(feed.body), id);
    }

    private static JSONObject responseObject(String body) {
        try {
            return new JSONObject(body);
        } catch (JSONException error) {
            throw new IllegalArgumentException("腾讯服务没有返回有效的视频号数据");
        }
    }

    static String[] playbackParameters(String playbackUrl) throws Exception {
        String token = "";
        String exportId = "";
        try {
            URI uri = URI.create(playbackUrl);
            if ("https".equalsIgnoreCase(uri.getScheme()) && "channels.weixin.qq.com".equalsIgnoreCase(uri.getHost())
                && uri.getRawQuery() != null) {
                for (String parameter : uri.getRawQuery().split("&")) {
                    if (parameter.startsWith("token=")) {
                        token = URLDecoder.decode(parameter.substring(6), "UTF-8");
                    } else if (parameter.startsWith("eid=")) {
                        exportId = URLDecoder.decode(parameter.substring(4), "UTF-8");
                    }
                }
            }
        } catch (IllegalArgumentException ignored) {
            // Use a fixed message so playback credentials cannot leak into the UI.
        }
        if (token.isEmpty() || exportId.isEmpty()) {
            throw new IllegalArgumentException("腾讯元宝未返回此视频的有效播放凭据");
        }
        return new String[] {token, exportId};
    }

    static VideoInfo parseFeed(JSONObject response, String id) {
        JSONObject data = response.optJSONObject("data");
        if (response.optInt("errCode", -1) != 0 || data == null) {
            throw new IllegalArgumentException("微信视频号未开放此作品的播放信息");
        }
        JSONObject warning = data.optJSONObject("errMsg");
        JSONObject feed = data.optJSONObject("feedInfo");
        if (feed == null || warning != null && warning.optInt("type") != 0) {
            throw new IllegalArgumentException("此作品目前无法通过微信视频号网页播放");
        }
        VideoInfo info = new VideoInfo();
        info.platform = "微信视频号";
        info.id = id;
        info.referer = FEED_PAGE;
        info.description = feed.optString("description");
        info.title = info.description.trim();
        if (info.title.isEmpty()) {
            info.title = "微信视频号视频";
        }
        JSONObject author = data.optJSONObject("authorInfo");
        if (author != null) {
            info.author = author.optString("nickname");
        } else {
            info.author = "";
        }
        info.cover = mediaUrl(feed.optString("coverUrl"));
        addVideo(info, feed.optJSONObject("h264VideoInfo"), false);
        addVideo(info, feed.optJSONObject("h265VideoInfo"), true);
        addVideo(info, feed, false);
        if (info.variants.isEmpty()) {
            throw new IllegalArgumentException("微信视频号未提供此作品可保存的无水印 MP4 视频源");
        }
        Collections.sort(info.variants, new Comparator<VideoInfo.Variant>() {
            @Override
            public int compare(VideoInfo.Variant left, VideoInfo.Variant right) {
                long leftPixels = (long) left.width * left.height;
                long rightPixels = (long) right.width * right.height;
                int size = Long.compare(rightPixels, leftPixels);
                if (size != 0) {
                    return size;
                }
                return Long.compare(right.bitrate, left.bitrate);
            }
        });
        return info;
    }

    private static void addVideo(VideoInfo info, JSONObject source, boolean hevc) {
        if (source == null || source.optInt("encFlag") != 0 || source.optBoolean("hasWatermark")
            || source.optInt("hasWatermark") != 0 || source.optBoolean("isEncrypted")) {
            return;
        }
        String url = mediaUrl(source.optString("videoUrl"));
        if (url.isEmpty() || URI.create(url).getPath().toLowerCase(Locale.ROOT).endsWith(".m3u8")) {
            return;
        }
        for (VideoInfo.Variant existing : info.variants) {
            if (existing.urls.contains(url)) {
                return;
            }
        }
        VideoInfo.Variant variant = new VideoInfo.Variant();
        VideoInfo.addUnmarkedUrl(variant.urls, url);
        if (variant.urls.isEmpty()) {
            return;
        }
        variant.width = source.optInt("width", source.optInt("videoWidth"));
        variant.height = source.optInt("height", source.optInt("videoHeight"));
        variant.bitrate = source.optLong("bitrate", source.optLong("videoBitrate"));
        variant.bytes = source.optLong("fileSize");
        variant.hevc = hevc;
        info.variants.add(variant);
    }

    private static String mediaUrl(String value) {
        try {
            URI uri = URI.create(value);
            if ("http".equalsIgnoreCase(uri.getScheme())) {
                uri = URI.create("https" + value.substring(4));
            }
            if ("https".equalsIgnoreCase(uri.getScheme()) && ShareLink.belongs(uri.getHost(), "video.qq.com")
                && uri.getUserInfo() == null && (uri.getPort() == -1 || uri.getPort() == 443)) {
                return uri.toString();
            }
        } catch (IllegalArgumentException ignored) {
            // Ignore invalid media URLs and keep other variants available.
        }
        return "";
    }
}
