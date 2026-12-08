/*******************************************************************************
 * Copyright (c) 2003-2026 Regents of the University of California and Broad Institute. All rights reserved.
 *******************************************************************************/
package org.genepattern.server.webapp.rest.api.v1.oauth.okta;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/** Small gson (2.3) helpers for the JSON documents Okta sends. */
public class OktaJson {
    private OktaJson() {
    }

    /** Parse a JSON object, or return null if the text isn't one (including absurdly deep nesting). */
    public static JsonObject parseObject(String text) {
        if (text == null) return null;
        try {
            JsonElement e = new JsonParser().parse(text);
            return e != null && e.isJsonObject() ? e.getAsJsonObject() : null;
        }
        catch (RuntimeException e) {
            return null;
        }
        catch (StackOverflowError e) {
            return null;
        }
    }

    /** The value if it is a JSON string, otherwise null. */
    public static String getString(JsonObject o, String name) {
        if (o == null || name == null) return null;
        JsonElement e = o.get(name);
        if (e == null || !e.isJsonPrimitive()) return null;
        JsonPrimitive p = e.getAsJsonPrimitive();
        return p.isString() ? p.getAsString() : null;
    }

    /** The value if it is a JSON number, otherwise null. */
    public static Long getLong(JsonObject o, String name) {
        if (o == null) return null;
        JsonElement e = o.get(name);
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) return null;
        try {
            return (long) e.getAsDouble();
        }
        catch (RuntimeException ex) {
            return null;
        }
    }

    /**
     * The strings in a value that is a JSON array of strings, or a single string. Non-string
     * items are skipped. An empty list if the value is missing.
     */
    public static List<String> getStringList(JsonObject o, String name) {
        List<String> list = new ArrayList<String>();
        if (o == null) return list;
        JsonElement e = o.get(name);
        if (e == null) return list;
        if (e.isJsonArray()) {
            JsonArray a = e.getAsJsonArray();
            for (int i = 0; i < a.size(); i++) {
                JsonElement item = a.get(i);
                if (item.isJsonPrimitive() && item.getAsJsonPrimitive().isString()) list.add(item.getAsString());
            }
        }
        else if (e.isJsonPrimitive() && e.getAsJsonPrimitive().isString()) {
            list.add(e.getAsString());
        }
        return list;
    }
}
