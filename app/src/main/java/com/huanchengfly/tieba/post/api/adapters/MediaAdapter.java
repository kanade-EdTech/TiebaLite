package com.huanchengfly.tieba.post.api.adapters;

import androidx.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.huanchengfly.tieba.post.api.models.ForumPageBean;

import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

public class MediaAdapter implements JsonDeserializer<List<ForumPageBean.MediaInfoBean>> {
    @Override
    public List<ForumPageBean.MediaInfoBean> deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
        List<ForumPageBean.MediaInfoBean> mediaInfoBeans = new ArrayList<>();
        if (json.isJsonArray()) {
            JsonArray jsonArray = json.getAsJsonArray();
            for (JsonElement element : jsonArray) {
                if (element.isJsonObject()) {
                    JsonObject jsonObject = element.getAsJsonObject();
                    String type = getNonNullString(jsonObject.get("type"));
                    if ("3".equals(type)) {
                        String big = getNonNullString(jsonObject.get("big_pic"));
                        String original = getNonNullString(jsonObject.get("origin_pic"));
                        String preview = getNonNullString(jsonObject.get("src_pic"));
                        if (big == null && original == null && preview == null) continue;
                        mediaInfoBeans.add(new ForumPageBean.MediaInfoBean()
                                .setType(type)
                                .setBigPic(big)
                                .setOriginPic(original)
                                .setSrcPic(preview)
                                .setIsGif(getNonNullString(jsonObject.get("is_gif")))
                                .setPostId(getNonNullString(jsonObject.get("post_id")))
                                .setIsLongPic(getNonNullString(jsonObject.get("is_long_pic")))
                                .setShowOriginalBtn(getNonNullString(jsonObject.get("show_original_btn"))));
                    }
                }
            }
        }
        return mediaInfoBeans;
    }

    @Nullable
    private String getNonNullString(JsonElement jsonElement) {
        if (jsonElement == null || !jsonElement.isJsonPrimitive()) return null;
        String value = jsonElement.getAsString().trim();
        return value.isEmpty() ? null : value;
    }
}
