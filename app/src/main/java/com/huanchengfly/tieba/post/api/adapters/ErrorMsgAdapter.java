package com.huanchengfly.tieba.post.api.adapters;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;

import java.lang.reflect.Type;

public class ErrorMsgAdapter implements JsonDeserializer<String> {
    @Override
    public String deserialize(JsonElement json, Type typeOfT, JsonDeserializationContext context) throws JsonParseException {
        // The optional field can be a string, an empty object or {"errmsg": "..."}.
        JsonElement message = json.isJsonObject() ? json.getAsJsonObject().get("errmsg") : json;
        return message != null && message.isJsonPrimitive() ? message.getAsString() : null;
    }
}
