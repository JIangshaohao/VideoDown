package com.videodown.service;

import org.springframework.stereotype.Service;

import java.net.URI;
import java.util.Locale;

@Service
public class PlatformService {
    public String normalize(String value) {
        if (value == null || value.trim().isEmpty()) {
            return "Other";
        }
        String compact = value.trim().toLowerCase(Locale.ROOT);
        if (compact.contains("youtube") || compact.contains("youtu.be")) return "YouTube";
        if (compact.contains("tiktok")) return "TikTok";
        if (compact.contains("instagram")) return "Instagram";
        if (compact.contains("facebook")) return "Facebook";
        if (compact.contains("vimeo")) return "Vimeo";
        if (compact.contains("twitter") || compact.equals("x") || compact.contains("x.com")) return "Twitter";
        if (compact.contains("reddit")) return "Reddit";
        if (compact.contains("pinterest")) return "Pinterest";
        if (compact.contains("dailymotion")) return "Dailymotion";
        if (compact.contains("soundcloud")) return "SoundCloud";
        if (compact.contains("tumblr")) return "Tumblr";
        if (compact.contains("naver")) return "NaverTV";
        return sanitize(value);
    }

    public String fromUrl(String url) {
        try {
            URI uri = URI.create(url);
            String host = uri.getHost();
            return normalize(host == null ? url : host);
        } catch (Exception ignored) {
            return "Other";
        }
    }

    public String safeFolderName(String platform) {
        return sanitize(normalize(platform));
    }

    private String sanitize(String value) {
        String cleaned = value == null ? "Other" : value.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return cleaned.isEmpty() ? "Other" : cleaned;
    }
}
