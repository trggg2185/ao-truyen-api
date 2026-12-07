package com.example.mymangaapp.mymangaapp.utils;

import jakarta.servlet.http.HttpServletRequest;

public final class HttpUtils {

    private HttpUtils() {}

    public static String getClientIp(HttpServletRequest request) {
        return request.getRemoteAddr();
    }
}
