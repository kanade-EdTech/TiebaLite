package com.huanchengfly.tieba.post.api.adapters;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.huanchengfly.tieba.post.api.models.ForumPageBean;

import java.lang.reflect.Type;

import okhttp3.HttpUrl;

public class VideoInfoAdapter implements JsonDeserializer<ForumPageBean.VideoInfoBean> {
    @Override
    public ForumPageBean.VideoInfoBean deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
        if (!json.isJsonObject()) return null;
        JsonObject video = json.getAsJsonObject();
        String url = readUrl(video.get("video_url"));
        String original = readUrl(video.get("origin_video_url"));
        if (url == null && original == null) return null;

        JsonObject valid = new JsonObject();
        valid.addProperty("video_url", url != null ? url : original);
        valid.addProperty("origin_video_url", original);
        valid.addProperty("thumbnail_url", readUrl(video.get("thumbnail_url")));
        return context.deserialize(valid, typeOfT);
    }

    private static String readUrl(JsonElement field) {
        if (field == null || !field.isJsonPrimitive() || !field.getAsJsonPrimitive().isString()) return null;
        String value = field.getAsString().trim();
        return HttpUrl.parse(value) == null ? null : value;
    }
}
