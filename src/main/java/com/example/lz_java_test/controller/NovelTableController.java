package com.example.lz_java_test.controller;

import com.example.lz_java_test.dto.NovelRequest;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/lz-api")
public class NovelTableController {

    /** novelName -> 小说元信息（表名、书名、作者、是否短篇小说）。表名必须来自该白名单，避免 SQL 注入。 */
    private static final Map<String, NovelMeta> NOVELS = Map.of(
            "unsheathed", new NovelMeta("unsheathed", "剑来", "烽火戏诸侯", false),
            "threeBody", new NovelMeta("threeBody", "三体", "刘慈欣", false),
            "conte", new NovelMeta("conte", "短篇小说", "", true));

    private final JdbcTemplate jdbcTemplate;

    public NovelTableController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 小说元信息：数据库表名、书名、作者；shortStory 为 true 时只支持正文接口。 */
    private record NovelMeta(String tableName, String title, String author, boolean shortStory) {
    }

    /**
     * 从数据库读取指定小说、指定卷的目录。
     * 未传 volumeNumber 时默认返回第一卷。
     */
    @PostMapping("/novel.table")
    public Map<String, Object> getNovelTable(@RequestBody NovelRequest request) {
        Map<String, Object> response = new LinkedHashMap<>();
        NovelMeta novel = resolveNovel(request, response);
        if (novel == null) {
            return response;
        }
        if (novel.shortStory()) {
            return error(response, 400, "该小说不支持目录接口");
        }

        int volumeNumber = request.getVolumeNumber() == null ? 1 : request.getVolumeNumber();
        if (volumeNumber <= 0) {
            return error(response, 400, "volumeNumber 必须是正整数");
        }

        String tableName = novel.tableName();
        List<Map<String, Object>> chapters = jdbcTemplate.query(
                "SELECT id, volume_id, volume_title, chapter_id, title, word_count "
                        + "FROM " + tableName + " WHERE volume_id = ? ORDER BY chapter_id",
                (resultSet, rowNumber) -> {
                    Map<String, Object> chapter = new LinkedHashMap<>();
                    chapter.put("id", resultSet.getInt("id"));
                    chapter.put("chapterId", resultSet.getInt("chapter_id"));
                    chapter.put("title", resultSet.getString("title"));
                    chapter.put("wordCount", resultSet.getInt("word_count"));
                    return chapter;
                },
                volumeNumber);

        if (chapters.isEmpty()) {
            return error(response, 404, "未找到第 " + volumeNumber + " 卷");
        }

        Map<String, Object> currentVolume = new LinkedHashMap<>();
        currentVolume.put("volumeId", volumeNumber);
        currentVolume.put("title", jdbcTemplate.queryForObject(
                "SELECT volume_title FROM " + tableName + " WHERE volume_id = ? LIMIT 1",
                String.class,
                volumeNumber));
        currentVolume.put("chapterTotal", chapters.size());
        currentVolume.put("chapters", chapters);

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("title", novel.title());
        data.put("author", novel.author());
        data.put("currentVolume", currentVolume);
        data.put("volumes", queryVolumeSummaries(tableName));

        response.put("success", true);
        response.put("code", 200);
        response.put("message", "小说目录获取成功");
        response.put("data", data);
        return response;
    }

    /**
     * 从数据库读取一章正文。
     * 长篇小说：有 volumeNumber 时，chapterId 表示卷内章节号；未提供 volumeNumber 时，chapterId
     * 表示目录接口返回的 id。
     * 短篇小说：volumeNumber 表示数据库主键 id。
     */
    @PostMapping("/novel.chapterInfo")
    public Map<String, Object> getNovelChapterInfo(@RequestBody NovelRequest request) {
        Map<String, Object> response = new LinkedHashMap<>();
        NovelMeta novel = resolveNovel(request, response);
        if (novel == null) {
            return response;
        }

        String tableName = novel.tableName();
        List<Map<String, Object>> chapters;
        if (novel.shortStory()) {
            if (request.getVolumeNumber() == null || request.getVolumeNumber() <= 0) {
                return error(response, 400, "volumeNumber 必须是正整数");
            }
            chapters = queryShortStoryById(tableName, request.getVolumeNumber());
        } else {
            if (request.getChapterId() == null || request.getChapterId() <= 0) {
                return error(response, 400, "chapterId 必须是正整数");
            }
            if (request.getVolumeNumber() == null) {
                chapters = queryChapterById(tableName, request.getChapterId());
            } else {
                chapters = queryChapterByVolumeAndChapterId(tableName, request.getVolumeNumber(),
                        request.getChapterId());
            }
        }

        if (chapters.isEmpty()) {
            return error(response, 404, "未找到指定章节");
        }

        response.put("success", true);
        response.put("code", 200);
        response.put("message", "章节内容获取成功");
        response.put("data", chapters.get(0));
        return response;
    }

    private NovelMeta resolveNovel(NovelRequest request, Map<String, Object> response) {
        if (request.getNovelName() == null || request.getNovelName().isBlank()) {
            error(response, 400, "novelName 不能为空");
            return null;
        }
        NovelMeta novel = NOVELS.get(request.getNovelName());
        if (novel == null) {
            error(response, 400, "暂不支持该小说: " + request.getNovelName());
            return null;
        }
        return novel;
    }

    private List<Map<String, Object>> queryVolumeSummaries(String tableName) {
        return jdbcTemplate.query(
                "SELECT volume_id, MAX(volume_title) AS volume_title, COUNT(*) AS chapter_total "
                        + "FROM " + tableName + " GROUP BY volume_id ORDER BY volume_id",
                (resultSet, rowNumber) -> {
                    Map<String, Object> volume = new LinkedHashMap<>();
                    volume.put("volumeId", resultSet.getInt("volume_id"));
                    volume.put("title", resultSet.getString("volume_title"));
                    volume.put("chapterTotal", resultSet.getInt("chapter_total"));
                    return volume;
                });
    }

    private List<Map<String, Object>> queryChapterById(String tableName, int id) {
        return jdbcTemplate.query(
                "SELECT id, volume_id, volume_title, chapter_id, title, content, word_count, read_time "
                        + "FROM " + tableName + " WHERE id = ?",
                (resultSet, rowNumber) -> toChapterContent(resultSet),
                id);
    }

    private List<Map<String, Object>> queryChapterByVolumeAndChapterId(String tableName, int volumeNumber,
            int chapterId) {
        return jdbcTemplate.query(
                "SELECT id, volume_id, volume_title, chapter_id, title, content, word_count, read_time "
                        + "FROM " + tableName + " WHERE volume_id = ? AND chapter_id = ?",
                (resultSet, rowNumber) -> toChapterContent(resultSet),
                volumeNumber,
                chapterId);
    }

    private List<Map<String, Object>> queryShortStoryById(String tableName, int id) {
        return jdbcTemplate.query(
                "SELECT id, author, title, content, novelType FROM " + tableName + " WHERE id = ?",
                (resultSet, rowNumber) -> {
                    Map<String, Object> chapter = new LinkedHashMap<>();
                    chapter.put("id", resultSet.getInt("id"));
                    chapter.put("author", resultSet.getString("author"));
                    chapter.put("title", resultSet.getString("title"));
                    chapter.put("content", resultSet.getString("content"));
                    chapter.put("novelType", resultSet.getString("novelType"));
                    return chapter;
                },
                id);
    }

    private Map<String, Object> toChapterContent(java.sql.ResultSet resultSet) throws java.sql.SQLException {
        Map<String, Object> chapter = new LinkedHashMap<>();
        chapter.put("id", resultSet.getInt("id"));
        chapter.put("volumeId", resultSet.getInt("volume_id"));
        chapter.put("volumeTitle", resultSet.getString("volume_title"));
        chapter.put("chapterId", resultSet.getInt("chapter_id"));
        chapter.put("title", resultSet.getString("title"));
        chapter.put("content", resultSet.getString("content"));
        chapter.put("wordCount", resultSet.getInt("word_count"));
        chapter.put("readTime", resultSet.getString("read_time"));
        return chapter;
    }

    private Map<String, Object> error(Map<String, Object> response, int code, String message) {
        response.put("success", false);
        response.put("code", code);
        response.put("message", message);
        return response;
    }
}