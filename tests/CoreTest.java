package cn.dousave.app;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import org.json.JSONArray;
import org.json.JSONObject;

public final class CoreTest {
    public static void main(String[] arguments) throws Exception {
        checkMediaSelection();
        String sample = "3.30 复制打开抖音，看看【数据与科学的作品】 https\\://v.douyin.com/RQtMd_5ce00/ 02/23 nDh:/ l@C.uf :7pm";
        check(ShareLink.extract(sample).equals("https://v.douyin.com/RQtMd_5ce00/"), "Full escaped share text");
        check(ShareLink.extract("链接 https://v.douyin.com/test/。）").equals("https://v.douyin.com/test/"), "Trailing punctuation");
        check(ShareLink.videoId("https://www.iesdouyin.com/share/video/7708260643380177914/?region=CN").equals("7708260643380177914"), "Share page ID");
        check(ShareLink.videoId("https://www.douyin.com/?modal_id=7708260643380177914").equals("7708260643380177914"), "Modal ID");
        check(!ShareLink.isDouyin("douyin.com.attacker.example"), "Reject lookalike host");
        boolean rejected = false;
        try {
            ShareLink.extract("https://douyin.com.attacker.example/video/7708260643380177914");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Reject unrelated URL");
        checkWeChatChannels();
        checkKuaishou();

        String fixture = new String(Files.readAllBytes(Paths.get(arguments[0])), StandardCharsets.UTF_8);
        VideoInfo video = VideoInfo.parse(fixture, "7708260643380177914");
        check(video.author.equals("数据与科学"), "Correct author");
        check(video.title.contains("执行速度"), "Correct title");
        check(video.variants.get(0).width == 1080 && video.variants.get(0).height == 1920, "Highest resolution first");
        check(!video.variants.get(0).hevc, "Prefer compatible H.264 at equal resolution");
        check(video.variants.size() >= 3, "Multiple quality options");
        for (VideoInfo.Variant variant : video.variants) {
            for (String url : variant.urls) {
                check(!url.contains("/playwm/") && url.startsWith("https://"), "No watermarked or insecure source");
            }
        }
        rejected = false;
        try {
            VideoInfo.parse(fixture, "6961737553342991651");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Reject unrelated recommended video");
        JSONObject modified = new JSONObject(fixture);
        JSONObject source = modified.getJSONObject("aweme_detail").getJSONObject("video");
        source.remove("bit_rate");
        source.remove("play_addr_h264");
        source.getJSONObject("play_addr").put("url_list", new org.json.JSONArray().put("https://www.douyin.com/aweme/v1/playwm/?video_id=watermark"));
        rejected = false;
        try {
            VideoInfo.parse(modified.toString(), "7708260643380177914");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Never fall back to watermarked source");
        check(ShareLink.platform(ShareLink.extract("笔记 https://xhslink.com/a/abc")).equals("小红书"), "XHS short link");
        check(ShareLink.platform(ShareLink.extract("分享 https://b23.tv/abc")).equals("B站"), "Bili short link");
        String biliShortLink = ShareLink.parseInput("【本视频由GPT-6.3 Astra 一次生成-哔哩哔哩】 https\\://bili2233.cn/ntQ3e0o");
        check(biliShortLink.equals("https://bili2233.cn/ntQ3e0o") && ShareLink.platform(biliShortLink).equals("B站"),
            "Bili2233 link in escaped share text");
        check(ShareLink.isBilibiliShortHost("BILI2233.CN"), "Bili2233 link uses short-link resolution");
        check(!ShareLink.isSupportedHost("bili2233.cn.attacker.example"), "Reject Bili2233 lookalike");
        String xhsLink = "https://www.xiaohongshu.com/explore/0123456789abcdef01234567?xsec_token=abc%2Fxyz%3D&xsec_source=app_share";
        check(ShareLink.extract(xhsLink).equals(xhsLink), "Preserve XHS access token");
        check(!ShareLink.isSupportedHost("bilibili.com.attacker.example"), "Reject Bili lookalike");
        rejected = false;
        try {
            ShareLink.extract("https://attacker@www.bilibili.com/video/BV1xx411c7mD");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Reject embedded credentials");
        StringBuilder hash = new StringBuilder();
        for (byte value : DouyinSigner.sm3("abc".getBytes(StandardCharsets.UTF_8))) {
            hash.append(String.format("%02x", value & 255));
        }
        check(hash.toString().equals("66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0"), "SM3 standard vector");
        JSONObject state = VideoResolver.objectAfter("<script>window.__INITIAL_STATE__={\"escaped\":\"} undefined\",\"value\":undefined,\"nested\":{\"a\":1}};</script>", "window.__INITIAL_STATE__");
        check(state.isNull("value") && state.getString("escaped").equals("} undefined"), "Balanced page JSON and undefined handling");
        JSONObject metadata = new JSONObject("{\"bvid\":\"BV1xx411c7mD\",\"title\":\"Test\",\"videos\":2,\"owner\":{\"name\":\"Owner\"}}");
        JSONObject page = new JSONObject("{\"page\":2,\"part\":\"Second\",\"duration\":5}");
        JSONObject play = new JSONObject("{\"dash\":{\"video\":[{\"codecs\":\"avc1.640028\",\"width\":1920,\"height\":1080,\"base_url\":\"https://example.invalid/video.m4s\",\"backup_url\":[\"https://example.invalid/backup.m4s\"]},{\"codecs\":\"hev1\",\"baseUrl\":\"https://example.invalid/hevc.m4s\"}],\"audio\":[{\"mime_type\":\"audio/mp4\",\"bandwidth\":128000,\"base_url\":\"https://example.invalid/audio.m4s\"}]}}");
        VideoInfo bili = VideoResolver.parseBili(metadata, page, play);
        check(bili.id.endsWith("_2") && bili.title.contains("Second"), "Correct Bili part");
        check(bili.variants.size() == 1 && bili.variants.get(0).audioUrls.size() == 1, "Bili video paired with audio");
        check(bili.variants.get(0).urls.size() == 2, "Bili backup CDN");
        play.getJSONObject("dash").getJSONArray("video").put(new JSONObject()
            .put("codecs", "hvc1.1.6.L120.90").put("width", 3840).put("height", 2160)
            .put("baseUrl", "https://example.invalid/uhd-hevc.m4s"));
        VideoInfo highQualityBili = VideoResolver.parseBili(metadata, page, play);
        check(highQualityBili.variants.get(0).width == 3840 && highQualityBili.variants.get(0).hevc,
            "Bili keeps highest HEVC quality instead of silently discarding it");
        play.getJSONObject("dash").remove("audio");
        rejected = false;
        try {
            VideoResolver.parseBili(metadata, page, play);
        } catch (Exception expected) {
            rejected = true;
        }
        check(rejected, "Do not save a silent DASH video when audio is missing");
        String noteId = "0123456789abcdef01234567";
        JSONObject note = new JSONObject("{\"noteId\":\"0123456789abcdef01234567\",\"title\":\"XHS test\",\"user\":{\"nickname\":\"Creator\"},\"video\":{\"consumer\":{\"originVideoKey\":\"stream/test.mp4\"},\"media\":{\"stream\":{\"h264\":[{\"width\":1080,\"height\":1920,\"duration\":5000,\"masterUrl\":\"https://example.invalid/marked.mp4\"}]}}}}");
        JSONObject xhsState = new JSONObject().put("note", new JSONObject().put("noteDetailMap", new JSONObject().put(noteId, new JSONObject().put("note", note))));
        VideoInfo xhs = VideoResolver.parseXhs(xhsState, noteId);
        check(xhs.platform.equals("小红书") && xhs.author.equals("Creator"), "XHS metadata");
        check(xhs.variants.size() == 1 && xhs.variants.get(0).urls.get(0).contains("xhscdn.com/stream/test.mp4"), "XHS original source only");
        note.getJSONObject("video").remove("consumer");
        rejected = false;
        try {
            VideoResolver.parseXhs(xhsState, noteId);
        } catch (Exception expected) {
            rejected = true;
        }
        check(rejected, "Reject XHS playback-only source");
        check(ShareLink.platform(ShareLink.extract("新闻联播云电脑关机 https\\://xhslink.cn/o/67YOrxwbrRh")).equals("小红书"), "XHS cn share domain");
        check(ImageMedia.detect(new java.io.ByteArrayInputStream(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, 0})).extension.equals(".jpg"), "Detect JPEG image signature");
        check(ImageMedia.detect(new java.io.ByteArrayInputStream("GIF89a".getBytes(StandardCharsets.US_ASCII))).extension.equals(".gif"), "Detect animated GIF without re-encoding");
        check(ImageMedia.detect(new java.io.ByteArrayInputStream(new byte[] {'R','I','F','F',0,0,0,0,'W','E','B','P'})).mime.equals("image/webp"), "Detect WebP image signature");
        check(ImageMedia.detect(new java.io.ByteArrayInputStream(new byte[] {0,0,0,24,'f','t','y','p','h','e','i','c',0,0,0,0,'m','i','f','1'})).mime.equals("image/heic"), "Detect HEIC image signature");
        check(ImageMedia.detect(new java.io.ByteArrayInputStream(new byte[] {0,0,0,24,'f','t','y','p','m','i','f','1',0,0,0,0,'a','v','i','f'})).mime.equals("image/avif"), "Detect AVIF compatible brand");
        boolean unsupportedImage = false;
        try {
            ImageMedia.detect(new java.io.ByteArrayInputStream("unsupported-image".getBytes(StandardCharsets.US_ASCII)));
        } catch (java.io.IOException expected) {
            unsupportedImage = true;
        }
        check(unsupportedImage, "Reject unrecognized image data");
        JSONObject mobileState = new JSONObject().put("noteData", new JSONObject().put("data", new JSONObject().put("noteData", note)));
        note.getJSONObject("video").put("consumer", new JSONObject().put("originVideoKey", "pre_post/test"));
        VideoInfo mobile = VideoResolver.parseXhs(mobileState, noteId);
        check(mobile.id.equals(noteId) && mobile.variants.size() == 1, "XHS mobile INITIAL_STATE structure");
        note.put("type", "normal");
        note.put("desc", "Photo post text");
        note.put("imageList", new org.json.JSONArray().put(new JSONObject()
            .put("fileId", "spectrum/1040g34o327lg12566g505pj2pr23cul1hs42fj8")
            .put("url", "http://sns-webpic-qc.xhscdn.com/202611171623/e7c65a4f749135a81c3af77d769051ba/spectrum/1040g34o327lg12566g505pj2pr23cul1hs42fj8!h5_1080jpg")));
        VideoInfo photoNote = VideoResolver.parseXhs(mobileState, noteId);
        check(photoNote.variants.isEmpty() && photoNote.images.size() == 1 && photoNote.images.get(0).urls.size() == 3, "XHS photo post with original CDN backups");
        check(photoNote.images.get(0).urls.get(0).startsWith("https://") && photoNote.description.equals("Photo post text"), "Photo HTTPS and body text");
        check(photoNote.images.get(0).urls.get(0).equals("https://sns-img-qc.xhscdn.com/spectrum/1040g34o327lg12566g505pj2pr23cul1hs42fj8"), "XHS uses full-resolution original, not watermarked H5 image");
        JSONObject imageWithoutId = new JSONObject(note.getJSONArray("imageList").getJSONObject(0).toString());
        imageWithoutId.remove("fileId");
        check(VideoResolver.xhsImageSources(imageWithoutId).equals(photoNote.images.get(0).urls), "XHS original key derived from signed webpic path when fileId is missing");
        JSONObject imageWithUrlPre = new JSONObject().put("urlPre",
            "https://sns-webpic-qc.xhscdn.com/202611171623/e7c65a4f749135a81c3af77d769051ba/spectrum/1040g34o327lg12566g505pj2pr23cul1hs42fj8!h5_1080jpg");
        check(VideoResolver.xhsImageSources(imageWithUrlPre).get(0).equals(photoNote.images.get(0).urls.get(0)),
            "XHS original image key can be recovered from urlPre when fileId and urlDefault are absent");
        for (String address : photoNote.images.get(0).urls) {
            check(!address.contains("!") && !address.contains("webpic"), "Never fall back to XHS watermarked transformations");
        }
        org.json.JSONArray xhsGallery = note.getJSONArray("imageList");
        xhsGallery.put(new JSONObject("{\"livePhoto\":true,\"fileId\":\"cover2\",\"stream\":{\"h264\":[{\"masterUrl\":\"https://sns-video-qc.xhscdn.com/live.mp4?watermark=1\",\"backupUrls\":[\"https://sns-video-bd.xhscdn.com/live.mp4\"]}]}}"));
        xhsGallery.put(new JSONObject().put("livePhoto", true).put("fileId", "cover3"));
        xhsGallery.put(new JSONObject().put("fileId", "image4"));
        VideoInfo xhsMotion = VideoResolver.parseXhs(mobileState, noteId);
        check(xhsMotion.hasMotion() && xhsMotion.images.size() == 5 && xhsMotion.unavailableMotionCount == 1, "Mixed XHS gallery preserves stills and motion while reporting an unavailable clip");
        check(xhsMotion.images.get(1).position == 2 && !xhsMotion.images.get(1).motion
            && xhsMotion.images.get(2).position == 2 && xhsMotion.images.get(2).motion
            && xhsMotion.images.get(2).urls.size() == 1
            && xhsMotion.images.get(2).urls.get(0).equals("https://sns-video-bd.xhscdn.com/live.mp4")
            && xhsMotion.images.get(3).position == 3 && !xhsMotion.images.get(3).motion
            && xhsMotion.images.get(4).position == 4, "XHS saves every still beside its matching motion clip");
        JSONObject snakeCaseLive = new JSONObject("{\"file_id\":\"image-five\",\"live_photo\":{\"media\":{\"stream\":{\"h265\":[{\"master_url\":\"//sns-video-bd.xhscdn.com/live-five.mp4\",\"backup_urls\":[\"https://sns-video-qc.xhscdn.com/live-five-backup.mp4\"]}]}}}}");
        java.util.ArrayList<String> snakeCaseMotionSources = VideoResolver.xhsMotionSources(snakeCaseLive);
        check(snakeCaseMotionSources.size() == 2
            && snakeCaseMotionSources.get(0).equals("https://sns-video-bd.xhscdn.com/live-five.mp4"),
            "XHS supports native live_photo.media.stream snake-case response: " + snakeCaseMotionSources);
        check(VideoResolver.xhsImageSources(snakeCaseLive).get(0).contains("image-five"),
            "XHS supports native snake-case still image file_id");
        rejected = false;
        try {
            VideoResolver.xhsImageSources(new JSONObject().put("fileId", "../private/file"));
        } catch (Exception expected) {
            rejected = true;
        }
        check(rejected, "Reject invalid XHS original key");
        check(BiliLogin.sessionCookie("SESSDATA=test%2Cvalue; bili_jct=csrf; DedeUserID=123; unrelated=secret")
            .equals("SESSDATA=test%2Cvalue; bili_jct=csrf; DedeUserID=123"), "Bili credentials retain only required platform cookies");
        check(BiliLogin.sessionCookie("bili_jct=csrf").isEmpty(), "A CSRF token alone is not a login session");
        check(BiliLogin.sessionCookie("SESSDATA=value\r\nInjected: bad").isEmpty(), "Reject cookie header injection");
        JSONObject photoDetail = new JSONObject(fixture).getJSONObject("aweme_detail");
        photoDetail.remove("video");
        photoDetail.put("images", new org.json.JSONArray().put(new JSONObject().put("url_list",
            new org.json.JSONArray().put("http://example.invalid/douyin.webp"))));
        VideoInfo douyinPhotos = VideoInfo.parse(new JSONObject().put("aweme_detail", photoDetail).toString(), "7708260643380177914");
        check(douyinPhotos.images.size() == 1 && douyinPhotos.variants.isEmpty(), "Douyin photo post without video");
        org.json.JSONArray douyinGallery = photoDetail.getJSONArray("images");
        douyinGallery.put(new JSONObject("{\"video\":{\"play_addr\":{\"url_list\":[\"https://www.douyin.com/aweme/v1/playwm/?video_id=bad\",\"//v.douyinvod.com/live.mp4\"]}},\"url_list\":[\"https://example.invalid/cover.webp\"]}"));
        douyinGallery.put(new JSONObject("{\"video\":{\"download_addr\":{\"url_list\":[\"https://www.douyin.com/aweme/v1/playwm/?video_id=bad\"]}},\"url_list\":[\"https://example.invalid/cover.webp\"]}"));
        VideoInfo douyinMotion = VideoInfo.parse(new JSONObject().put("aweme_detail", photoDetail).toString(), "7708260643380177914");
        check(douyinMotion.images.size() == 4 && !douyinMotion.images.get(0).motion && douyinMotion.hasMotion()
            && !douyinMotion.images.get(1).motion && douyinMotion.images.get(2).motion
            && !douyinMotion.images.get(3).motion
            && douyinMotion.images.get(3).position == 3
            && douyinMotion.images.get(2).urls.equals(java.util.Collections.singletonList("https://v.douyinvod.com/live.mp4")),
            "Douyin saves each still beside its motion clip and rejects a marked candidate");
        check(douyinMotion.unavailableMotionCount == 1 && !douyinMotion.galleryNotice().isEmpty(),
            "A Douyin unavailable motion item is reported rather than saved as a static cover");
        JSONObject nestedDouyinLive = new JSONObject("{\"live_photo\":{\"media\":{\"stream\":{\"h265\":[{\"master_url\":\"https://v.douyinvod.com/nested-live.mp4\"}]}}},\"url_list\":[\"https://example.invalid/nested-cover.webp\"]}");
        photoDetail.put("images", new org.json.JSONArray().put(nestedDouyinLive));
        VideoInfo nestedDouyinResult = VideoInfo.parse(new JSONObject().put("aweme_detail", photoDetail).toString(), "7708260643380177914");
        check(nestedDouyinResult.images.size() == 2 && nestedDouyinResult.images.get(0).position == 1
            && !nestedDouyinResult.images.get(0).motion && nestedDouyinResult.images.get(1).motion
            && nestedDouyinResult.images.get(1).urls.get(0).contains("nested-live.mp4"),
            "Douyin nested live_photo.media.stream preserves the still and motion pair");
        photoDetail.remove("images");
        VideoInfo textOnly = VideoInfo.parse(new JSONObject().put("aweme_detail", photoDetail).toString(), "7708260643380177914");
        check(textOnly.images.isEmpty() && textOnly.variants.isEmpty() && !textOnly.description.isEmpty(), "Text-only metadata");
        check(ShareLink.videoId("https://www.douyin.com/note/7708260643380177914").equals("7708260643380177914"), "Douyin note URL");
        String command = "8:/-a :9pm 02/22 U@Y.Mj 【“何不食肉糜”：为什么总有人站着说话不腰疼？】长按复制打开抖音，即可阅读文章 ︽︽b20eVzrttZitb9ŠŠ";
        check(ShareLink.commandCode(command).equals("b20eVzrttZitb9"), "User article command with mixed delimiters");
        check(ShareLink.parseInput(command).equals(command) && ShareLink.platform(command).equals("抖音"), "Command accepted by automatic input flow");
        check(ShareLink.commandCode("︽︽b20eVzrttZitb9ŠŠ").isEmpty(), "Require Douyin context for token recognition");
        check(ShareLink.commandCode("复制打开抖音 ︽︽abcŠŠ").isEmpty(), "Reject incomplete token");
        check(ShareLink.parseInput(command + " https://v.douyin.com/test/").equals("https://v.douyin.com/test/"), "Prefer real URL over token");
        check(ShareLink.videoId("https://www.douyin.com/article/7708756233431436544").equals("7708756233431436544"), "Article URL ID");
        check(VideoResolver.parseCommandResponse(200, "{\"code\":200,\"data\":{\"item_id\":\"7708756233431436544\"}}").equals("7708756233431436544"), "Validate command service item ID");
        for (String invalid : new String[] {"{\"code\":400}", "{\"code\":200,\"data\":{\"item_id\":\"https://attacker.example\"}}", "<html>Error</html>"}) {
            rejected = false;
            try {
                VideoResolver.parseCommandResponse(200, invalid);
            } catch (Exception expected) {
                rejected = true;
            }
            check(rejected, "Reject invalid command service response");
        }
        JSONObject articleDetail = new JSONObject(fixture).getJSONObject("aweme_detail");
        String fullBody = "第一段完整正文。\n\n![](https://example.invalid/article.jpg width=1080 height=720)\n\n最后一段正文。";
        JSONObject article = new JSONObject().put("article_id", "7708260643380177914").put("article_title", "长文章标题")
            .put("article_content", new JSONObject().put("long_article_abstract", "截断摘要…").put("markdown", fullBody).toString());
        articleDetail.put("article_info", article);
        String articleJson = new JSONObject().put("aweme_detail", articleDetail).toString();
        VideoInfo parsedArticle = VideoInfo.parse(articleJson, "7708260643380177914");
        check(parsedArticle.article && parsedArticle.variants.isEmpty(), "Article takes precedence over accompanying video");
        check(parsedArticle.title.equals("长文章标题") && parsedArticle.description.equals(fullBody), "Preserve full article rather than abstract or share text");
        check(parsedArticle.images.size() == 1 && parsedArticle.images.get(0).urls.get(0).equals("https://example.invalid/article.jpg"), "Extract article Markdown image without dimensions");
        article.put("fe_data", new JSONObject().put("image_list", new org.json.JSONArray().put(new JSONObject()
            .put("origin_image_url", "https://example.invalid/original.jpg").put("markdown_url", "https://example.invalid/article.jpg"))).toString());
        parsedArticle = VideoInfo.parse(new JSONObject().put("aweme_detail", articleDetail).toString(), "7708260643380177914");
        check(parsedArticle.images.size() == 1 && parsedArticle.images.get(0).urls.size() == 2
            && parsedArticle.cover.equals("https://example.invalid/original.jpg"), "Prefer structured article original image with backup");
        article.put("article_content", new JSONObject().put("long_article_abstract", "摘要").toString());
        rejected = false;
        try {
            VideoInfo.parse(new JSONObject().put("aweme_detail", articleDetail).toString(), "7708260643380177914");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Reject summary-only article instead of claiming full text");
        System.out.println("All core checks passed. Best source: " + video.variants.get(0).label());
    }

    private static void checkMediaSelection() throws Exception {
        VideoInfo gallery = new VideoInfo();
        java.util.ArrayList<String> first = new java.util.ArrayList<>();
        first.add("https://p2.a.yximgs.com/first.jpg");
        java.util.ArrayList<String> still = new java.util.ArrayList<>();
        still.add("https://p2.a.yximgs.com/live.jpg");
        java.util.ArrayList<String> motion = new java.util.ArrayList<>();
        motion.add("https://v1.kwaicdn.com/live.mp4");
        gallery.addStillImage(first, 1);
        gallery.addStillImage(still, 3);
        gallery.addMotion(motion, 3);
        gallery.addStillImage(first, 5);
        java.util.List<VideoInfo.GalleryChoice> options = gallery.galleryChoices();
        check(options.size() == 3 && options.get(1).position == 3 && options.get(1).preview.equals(still.get(0)),
            "Selection groups a Live Photo pair under one original position with a still preview");
        java.util.List<VideoInfo.GalleryEntry> live = gallery.selectedGallery(java.util.Collections.singleton(3));
        check(live.size() == 2 && !live.get(0).motion && live.get(1).motion
            && live.get(0).position == 3 && live.get(1).position == 3, "Selecting a Live Photo keeps both files only");
        java.util.Set<Integer> reversed = new java.util.LinkedHashSet<>();
        reversed.add(5);
        reversed.add(1);
        java.util.List<VideoInfo.GalleryEntry> subset = gallery.selectedGallery(reversed);
        check(subset.size() == 2 && subset.get(0).position == 1 && subset.get(1).position == 5,
            "Gallery subset keeps the post order and original indices");
        check(gallery.selectedGallery(java.util.Collections.emptySet()).isEmpty() && gallery.images.size() == 4,
            "Empty selection saves nothing and leaves the parsed work intact");

        JSONArray pages = new JSONArray()
            .put(new JSONObject().put("page", 1).put("part", "First").put("cid", 1001))
            .put(new JSONObject().put("page", 3).put("part", "Third").put("cid", 3001));
        java.util.List<VideoInfo.BiliPart> parts = VideoResolver.biliParts(pages);
        check(parts.size() == 2 && parts.get(1).number == 3 && parts.get(1).label().equals("P3 · Third"),
            "Bilibili selection shows published page numbers and titles");
        check(VideoResolver.biliPage(pages, 3).getLong("cid") == 3001, "Selected part resolves its own CID");
        boolean rejected = false;
        try {
            VideoResolver.biliPage(pages, 2);
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Missing Bilibili part never resolves to a neighboring video");
    }

    private static void checkKuaishou() throws Exception {
        String link = ShareLink.extract("https\\://v.kuaishou.com/nNGE5bJp 当你拥有强者思维方式");
        check(link.equals("https://v.kuaishou.com/nNGE5bJp"), "Kuaishou full share text");
        check(ShareLink.platform(link).equals("快手"), "Kuaishou platform detection");
        check(ShareLink.isKuaishou("v.m.chenzhongtech.com"), "Kuaishou mobile share redirect");
        check(!ShareLink.isKuaishou("kuaishou.com.example.org"), "Reject Kuaishou lookalike");

        JSONObject h264 = new JSONObject();
        h264.put("videoCodec", "avc");
        h264.put("width", 1280);
        h264.put("height", 720);
        h264.put("avgBitrate", 1138);
        h264.put("fileSize", 8139823);
        h264.put("url", "https://v23-3.kwaicdn.com/test.mp4?pkey=keep");
        h264.put("backupUrl", new org.json.JSONArray()
            .put("https://v1.kwaicdn.com/test.mp4?pkey=backup")
            .put("https://kwaicdn.com.example.org/test.mp4")
            .put("https://v1.kwaicdn.com:8443/test.mp4")
            .put("https://v1.kwaicdn.com/test.mp4?watermark=1"));
        JSONObject h265 = new JSONObject(h264.toString());
        h265.put("videoCodec", "hevc");
        h265.put("url", "https://v1.kwaicdn.com/hevc.mp4");
        h265.remove("backupUrl");
        JSONObject marked = new JSONObject(h264.toString()).put("hasWatermark", true);
        JSONObject muted = new JSONObject(h264.toString()).put("mute", true);
        JSONObject hidden = new JSONObject(h264.toString()).put("hidden", true);
        org.json.JSONArray sources = new org.json.JSONArray().put(h265).put(h264).put(marked).put(muted).put(hidden);
        JSONObject set = new JSONObject().put("representation", sources);
        JSONObject manifest = new JSONObject().put("adaptationSet", new org.json.JSONArray().put(set));
        JSONObject photo = new JSONObject().put("photoId", "5219672180666550016").put("photoType", "VIDEO")
            .put("caption", "当你拥有强者思维方式").put("userName", "Test").put("duration", 57200)
            .put("coverUrls", new org.json.JSONArray().put(new JSONObject().put("url", "https://p2.a.yximgs.com/test.jpg")))
            .put("manifest", manifest);
        JSONObject section = new JSONObject().put("result", 1).put("photo", photo);
        JSONObject state = new JSONObject().put("opaque-share-key", section);
        String html = "<script>window.INIT_STATE = " + state + "</script>";
        java.net.URI page = java.net.URI.create("https://v.m.chenzhongtech.com/fw/photo/abc?shareObjectId=5219672180666550016");
        VideoInfo video = Kuaishou.parsePage(html, page);
        check(video.title.equals("当你拥有强者思维方式") && video.author.equals("Test"), "Kuaishou video metadata");
        check(video.duration == 57200 && video.cover.endsWith(".jpg"), "Kuaishou duration and cover");
        check(video.variants.size() == 2 && !video.variants.get(0).hevc, "Kuaishou variants prefer H.264 at equal quality");
        check(video.variants.get(0).width == 1280 && video.variants.get(0).bitrate == 1138000, "Kuaishou reported quality");
        check(video.variants.get(0).urls.size() == 2 && video.variants.get(0).urls.get(0).endsWith("pkey=keep"),
            "Kuaishou signed primary and safe backup URLs");
        boolean rejected = false;
        try {
            Kuaishou.parsePage(html, java.net.URI.create("https://v.m.chenzhongtech.com/fw/photo/other?shareObjectId=2"));
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Reject mismatched Kuaishou work");
        checkKuaishouPictures(state);
    }

    private static void checkKuaishouPictures(JSONObject state) throws Exception {
        JSONArray covers = new JSONArray()
            .put(new JSONObject().put("url", "https://p2.a.yximgs.com/cover.jpg"));
        JSONObject atlasPhoto = new JSONObject().put("photoId", "5254856551762898964")
            .put("photoType", "HORIZONTAL_ATLAS").put("coverUrls", covers);
        JSONObject atlas = new JSONObject()
            .put("cdnList", new JSONArray().put(new JSONObject().put("cdn", "p2.a.yximgs.com")))
            .put("cdn", new JSONArray().put("p2.a.yximgs.com").put("p23.a.yximgs.com").put("yximgs.com.example.org"))
            .put("list", new JSONArray().put("/ufile/atlas/first.jpg?key=keep")
                .put("https://yximgs.com.example.org/foreign.jpg")
                .put("/ufile/atlas/marked.jpg?watermark=1")
                .put("/ufile/atlas/last.jpg"));
        JSONObject atlasWork = new JSONObject().put("result", 1).put("photo", atlasPhoto).put("atlas", atlas);
        state.put("atlas-work", atlasWork);
        java.net.URI atlasPage = java.net.URI.create("https://v.m.chenzhongtech.com/fw/photo/test?shareObjectId=5254856551762898964");
        VideoInfo images = Kuaishou.parsePage("window.INIT_STATE = " + state, atlasPage);
        check(images.variants.isEmpty() && images.images.size() == 2 && !images.hasMotion(),
            "Atlas uses its published gallery instead of a single cover or unrelated entries");
        check(images.images.get(0).position == 1 && images.images.get(1).position == 4,
            "Atlas retains the order and original indices of allowed images");
        check(images.images.get(0).urls.size() == 2
            && images.cover.equals("https://p2.a.yximgs.com/ufile/atlas/first.jpg?key=keep")
            && images.images.get(0).urls.get(1).equals("https://p23.a.yximgs.com/ufile/atlas/first.jpg?key=keep"),
            "Atlas retains query and distinct platform CDN backups");
        atlasPhoto.put("photoType", "VERTICAL_ATLAS").put("ext_params", new JSONObject().put("atlas", atlas));
        atlasWork.remove("atlas");
        images = Kuaishou.parsePage("window.INIT_STATE = " + state, atlasPage);
        check(images.images.size() == 2, "Vertical atlas reads the gallery from photo ext_params");

        JSONObject single = new JSONObject().put("photoId", "5191524633943843517")
            .put("photoType", "SINGLE_PICTURE").put("coverUrls", covers)
            .put("webpCoverUrls", new JSONArray()
                .put(new JSONObject().put("url", "https://p2.a.yximgs.com/cover.jpg"))
                .put(new JSONObject().put("url", "https://p23.a.yximgs.com/cover.webp")))
            .put("mainMvUrls", new JSONArray());
        JSONObject soundtrack = new JSONObject().put("music", "/ufile/atlas/sound.m4a");
        JSONObject singleWork = new JSONObject().put("result", 1).put("photo", single).put("single", soundtrack);
        state.put("single-work", singleWork);
        java.net.URI singlePage = java.net.URI.create("https://v.m.chenzhongtech.com/fw/photo/test?shareObjectId=5191524633943843517");
        VideoInfo still = Kuaishou.parsePage("window.INIT_STATE = " + state, singlePage);
        check(still.images.size() == 1 && still.images.get(0).urls.size() == 2 && !still.hasMotion(),
            "A single picture with separate music remains a single image with CDN backups");
        check(still.qualityMessage.contains("未提供动态画面"), "Single picture reports unavailable motion");

        single.put("mainMvUrls", new JSONArray()
            .put(new JSONObject().put("url", "https://v1.kwaicdn.com/not-video.m4a"))
            .put(new JSONObject().put("url", "https://v1.kwaicdn.com/marked.mp4?watermark=1"))
            .put(new JSONObject().put("url", "https://kwaicdn.com.example.org/foreign.mp4"))
            .put(new JSONObject().put("url", "https://v1.kwaicdn.com/motion.mp4?pkey=keep")));
        VideoInfo live = Kuaishou.parsePage("window.INIT_STATE = " + state, singlePage);
        check(live.hasMotion() && live.images.size() == 2 && live.variants.isEmpty(),
            "Single picture with a published direct MP4 saves both media items as a gallery");
        check(live.images.get(0).position == 1 && live.images.get(1).position == 1
            && live.images.get(1).urls.size() == 1
            && live.images.get(1).urls.get(0).endsWith("motion.mp4?pkey=keep"),
            "Motion is paired with the original photo and uses only the allowed MP4 resource");
    }

    private static void checkWeChatChannels() throws Exception {
        String link = "https://weixin.qq.com/sph/AuIHLVj5Q7";
        String extracted = ShareLink.extract("分享 " + link + "/?from=share。");
        check(link.equals(extracted) && ShareLink.platform(extracted).equals("微信视频号"), "Extract Channels share link");
        check(!WeChatChannels.hasSession("hy_user=user") && !WeChatChannels.hasSession("hy_user=user; hy_token=token\r\n"),
            "Missing or invalid Yuanbao session");
        check(WeChatChannels.hasSession("hy_user=user; hy_token=token"), "Recognize complete Yuanbao session");
        boolean rejected = false;
        try {
            new VideoResolver().resolve(link);
        } catch (IllegalArgumentException expected) {
            rejected = expected.getMessage().contains("视频号登录");
        }
        check(rejected, "Unauthenticated Channels link prompts login");
        String[] playback = WeChatChannels.playbackParameters(
            "https://channels.weixin.qq.com/finder-preview/pages/feed?token=a%2Bb%3D&eid=video%2F1");
        check(playback[0].equals("a+b=") && playback[1].equals("video/1"), "Preserve returned playback token and ID");
        rejected = false;
        try {
            WeChatChannels.playbackParameters("https://channels.weixin.qq.com.example/feed?token=a&eid=b");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Reject untrusted playback URL");
        JSONObject feed = new JSONObject().put("description", "Channels clip")
            .put("videoUrl", "https://finder.video.qq.com/marked.mp4").put("hasWatermark", true)
            .put("h264VideoInfo", new JSONObject().put("videoUrl", "https://finder.video.qq.com/720.mp4")
                .put("width", 720).put("height", 1280))
            .put("h265VideoInfo", new JSONObject().put("videoUrl", "https://finder.video.qq.com/1080.mp4")
                .put("width", 1080).put("height", 1920));
        JSONObject reply = new JSONObject().put("errCode", 0)
            .put("data", new JSONObject().put("feedInfo", feed).put("authorInfo", new JSONObject().put("nickname", "Creator")));
        VideoInfo video = WeChatChannels.parseFeed(reply, "AuIHLVj5Q7");
        check(video.variants.size() == 2 && video.variants.get(0).width == 1080 && video.variants.get(0).hevc
            && video.author.equals("Creator"), "Channels excludes marked source and orders quality");
        feed.getJSONObject("h264VideoInfo").put("encFlag", 1);
        feed.getJSONObject("h265VideoInfo").put("videoUrl", "https://finder.video.qq.com.example/1080.mp4");
        rejected = false;
        try {
            WeChatChannels.parseFeed(reply, "AuIHLVj5Q7");
        } catch (IllegalArgumentException expected) {
            rejected = true;
        }
        check(rejected, "Channels rejects encrypted and untrusted sources");
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
        System.out.println("PASS: " + message);
    }
}
