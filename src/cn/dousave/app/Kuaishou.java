package cn.dousave.app;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

final class Kuaishou {
    private static final String MOBILE_AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 "
        + "(KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36";
    private static final String STATE_MARKER = "window.INIT_STATE";

    private Kuaishou() {}

    static VideoInfo resolve(String link) throws Exception {
        HashMap<String, String> headers = new HashMap<>();
        // The mobile share page publishes the work's media in its initial state.
        headers.put("User-Agent", MOBILE_AGENT);
        HttpClient.Response response = new HttpClient().request(link, "GET", "", "", headers);
        URI page = URI.create(response.url);
        if (response.code != 200 || !ShareLink.isKuaishou(page.getHost())) {
            throw new IllegalArgumentException("快手分享页暂不可用，请重新复制作品分享链接");
        }
        return parsePage(response.body, page);
    }

    static VideoInfo parsePage(String body, URI page) throws Exception {
        JSONObject state;
        try {
            state = VideoResolver.objectAfter(body, STATE_MARKER);
        } catch (JSONException error) {
            throw new IllegalArgumentException("快手分享页返回了无法读取的作品数据");
        }
        JSONObject work = findWork(state, page);
        if (work == null) {
            throw new IllegalArgumentException("快手分享页未提供与链接匹配的公开作品");
        }

        JSONObject photo = work.getJSONObject("photo");
        String photoType = photo.optString("photoType");
        VideoInfo info = new VideoInfo();
        info.platform = "快手";
        info.id = photo.optString("photoId");
        info.author = photo.optString("userName");
        info.duration = photo.optLong("duration");
        info.description = photo.optString("caption");
        info.title = info.description.trim();
        info.referer = "https://" + page.getHost() + "/";
        if (photoType.equals("HORIZONTAL_ATLAS") || photoType.equals("VERTICAL_ATLAS")) {
            addAtlas(info, work, photo);
            return info;
        }
        if (photoType.equals("SINGLE_PICTURE")) {
            addSinglePicture(info, photo);
            return info;
        }
        if (!photoType.equals("VIDEO")) {
            throw new IllegalArgumentException("暂不支持此快手作品类型");
        }
        if (info.title.isEmpty()) {
            info.title = "快手视频";
        }
        info.cover = findCover(photo.optJSONArray("coverUrls"));

        JSONObject manifest = photo.optJSONObject("manifest");
        if (manifest != null) {
            JSONArray sets = manifest.optJSONArray("adaptationSet");
            if (sets != null) {
                for (int index = 0; index < sets.length(); index++) {
                    JSONObject set = sets.optJSONObject(index);
                    if (set != null) {
                        addRepresentations(info, set.optJSONArray("representation"));
                    }
                }
            }
        }
        if (info.variants.isEmpty()) {
            throw new IllegalArgumentException("快手未提供可保存的 MP4 视频源");
        }
        Collections.sort(info.variants, new Comparator<VideoInfo.Variant>() {
            @Override
            public int compare(VideoInfo.Variant first, VideoInfo.Variant second) {
                long firstPixels = (long) first.width * first.height;
                long secondPixels = (long) second.width * second.height;
                int resolution = Long.compare(secondPixels, firstPixels);
                if (resolution != 0) {
                    return resolution;
                }
                int codec = Boolean.compare(first.hevc, second.hevc);
                if (codec != 0) {
                    return codec;
                }
                return Long.compare(second.bitrate, first.bitrate);
            }
        });
        return info;
    }

    private static JSONObject findWork(JSONObject state, URI page) {
        String requestedId = "";
        String query = page.getRawQuery();
        if (query != null) {
            for (String parameter : query.split("&")) {
                if (parameter.matches("shareObjectId=[0-9]{1,25}")) {
                    requestedId = parameter.substring("shareObjectId=".length());
                }
            }
        }
        JSONObject onlyWork = null;
        int workCount = 0;
        Iterator<String> keys = state.keys();
        while (keys.hasNext()) {
            JSONObject section = state.optJSONObject(keys.next());
            if (section == null || section.optInt("result") != 1) {
                continue;
            }
            JSONObject photo = section.optJSONObject("photo");
            if (photo == null || !photo.optString("photoId").matches("[A-Za-z0-9]{1,40}")) {
                continue;
            }
            if (photo.optString("photoId").equals(requestedId)) {
                return section;
            }
            onlyWork = section;
            workCount += 1;
        }
        if (requestedId.isEmpty() && workCount == 1) {
            return onlyWork;
        }
        return null;
    }

    private static void addAtlas(VideoInfo info, JSONObject work, JSONObject photo) {
        JSONObject atlas = work.optJSONObject("atlas");
        if (atlas == null) {
            JSONObject extra = photo.optJSONObject("ext_params");
            if (extra != null) {
                atlas = extra.optJSONObject("atlas");
            }
        }
        if (atlas != null) {
            JSONArray paths = atlas.optJSONArray("list");
            ArrayList<String> hosts = new ArrayList<>();
            JSONArray cdnList = atlas.optJSONArray("cdnList");
            if (cdnList != null) {
                for (int index = 0; index < cdnList.length(); index++) {
                    JSONObject cdn = cdnList.optJSONObject(index);
                    if (cdn != null) {
                        addImageHost(hosts, cdn.optString("cdn"));
                    }
                }
            }
            JSONArray legacyHosts = atlas.optJSONArray("cdn");
            if (legacyHosts != null) {
                for (int index = 0; index < legacyHosts.length(); index++) {
                    addImageHost(hosts, legacyHosts.optString(index));
                }
            }
            if (paths != null) {
                for (int index = 0; index < paths.length(); index++) {
                    String path = paths.optString(index);
                    ArrayList<String> urls = new ArrayList<>();
                    if (path.startsWith("/") && !path.startsWith("//")) {
                        for (String host : hosts) {
                            VideoInfo.addUnmarkedUrl(urls, mediaUrl("https://" + host + path, true));
                        }
                    } else {
                        VideoInfo.addUnmarkedUrl(urls, mediaUrl(path, true));
                    }
                    if (!urls.isEmpty()) {
                        info.addStillImage(urls, index + 1);
                    }
                }
            }
        }
        if (info.images.isEmpty()) {
            throw new IllegalArgumentException("快手分享页未提供可保存的图集原图");
        }
        if (info.title.isEmpty()) {
            info.title = "快手图集";
        }
        info.cover = info.images.get(0).urls.get(0);
    }

    private static void addImageHost(ArrayList<String> hosts, String host) {
        if (host.matches("[A-Za-z0-9.-]+") && NetworkPolicy.isKuaishouImageHost(host) && !hosts.contains(host)) {
            hosts.add(host);
        }
    }

    private static void addSinglePicture(VideoInfo info, JSONObject photo) {
        ArrayList<String> stillUrls = new ArrayList<>();
        addMediaUrls(stillUrls, photo.optJSONArray("coverUrls"), true);
        addMediaUrls(stillUrls, photo.optJSONArray("webpCoverUrls"), true);
        if (stillUrls.isEmpty()) {
            throw new IllegalArgumentException("快手分享页未提供可保存的图片");
        }
        if (info.title.isEmpty()) {
            info.title = "快手图片";
        }
        info.cover = stillUrls.get(0);
        info.addStillImage(stillUrls, 1);

        ArrayList<String> motionUrls = new ArrayList<>();
        addMediaUrls(motionUrls, photo.optJSONArray("mainMvUrls"), false);
        if (!motionUrls.isEmpty()) {
            info.addMotion(motionUrls, 1);
        } else {
            info.qualityMessage = "可保存静态图片，快手分享页未提供动态画面";
        }
    }

    private static void addMediaUrls(ArrayList<String> urls, JSONArray sources, boolean image) {
        if (sources == null) {
            return;
        }
        for (int index = 0; index < sources.length(); index++) {
            JSONObject source = sources.optJSONObject(index);
            if (source != null && !source.optBoolean("hasWatermark") && source.optInt("hasWatermark") == 0) {
                VideoInfo.addUnmarkedUrl(urls, mediaUrl(source.optString("url"), image));
            }
        }
    }

    private static String findCover(JSONArray covers) {
        if (covers != null) {
            for (int index = 0; index < covers.length(); index++) {
                JSONObject cover = covers.optJSONObject(index);
                if (cover != null) {
                    String url = mediaUrl(cover.optString("url"), true);
                    if (!url.isEmpty()) {
                        return url;
                    }
                }
            }
        }
        return "";
    }

    private static void addRepresentations(VideoInfo info, JSONArray representations) {
        if (representations == null) {
            return;
        }
        for (int index = 0; index < representations.length(); index++) {
            JSONObject source = representations.optJSONObject(index);
            if (source == null || source.optBoolean("hidden") || source.optBoolean("mute")
                || source.optBoolean("hasWatermark") || source.optInt("hasWatermark") != 0) {
                continue;
            }
            String codec = source.optString("videoCodec");
            if (!codec.equals("avc") && !codec.equals("hevc")) {
                continue;
            }
            VideoInfo.Variant variant = new VideoInfo.Variant();
            variant.width = source.optInt("width");
            variant.height = source.optInt("height");
            if (variant.width <= 0 || variant.height <= 0) {
                continue;
            }
            variant.hevc = codec.equals("hevc");
            variant.bitrate = source.optLong("avgBitrate") * 1000;
            variant.bytes = source.optLong("fileSize");
            VideoInfo.addUnmarkedUrl(variant.urls, mediaUrl(source.optString("url"), false));
            JSONArray backups = source.optJSONArray("backupUrl");
            if (backups != null) {
                for (int backupIndex = 0; backupIndex < backups.length(); backupIndex++) {
                    VideoInfo.addUnmarkedUrl(variant.urls, mediaUrl(backups.optString(backupIndex), false));
                }
            }
            if (!variant.urls.isEmpty()) {
                info.variants.add(variant);
            }
        }
    }

    private static String mediaUrl(String value, boolean image) {
        try {
            URI url = URI.create(value);
            if ("http".equalsIgnoreCase(url.getScheme())) {
                url = URI.create("https" + value.substring(4));
            }
            if (!"https".equalsIgnoreCase(url.getScheme()) || url.getUserInfo() != null
                || url.getPort() != -1 && url.getPort() != 443) {
                return "";
            }
            if (image && NetworkPolicy.isKuaishouImageHost(url.getHost())) {
                return url.toString();
            }
            if (!image && NetworkPolicy.isKuaishouVideoHost(url.getHost())
                && url.getPath().toLowerCase(Locale.ROOT).endsWith(".mp4")) {
                return url.toString();
            }
        } catch (IllegalArgumentException ignored) {
            // Invalid URLs do not prevent other published streams from being used.
        }
        return "";
    }
}
