package com.lsoftware.restauco.infrastructure.mcp;

import com.lsoftware.restauco.entity.exception.DomainException;

import java.util.List;
import java.util.Map;

/** Typed access to the arguments of a tool call. */
public record McpArgs(Map<String, Object> values) {

    public String string(String name) {
        Object v = values.get(name);
        return v == null || v.toString().isBlank() ? null : v.toString().strip();
    }

    public String requiredString(String name) {
        String v = string(name);
        if (v == null) throw missing(name);
        return v;
    }

    public Long id(String name) {
        Object v = values.get(name);
        if (v == null || v.toString().isBlank()) return null;
        if (v instanceof Number n) return n.longValue();
        try {
            return Long.parseLong(v.toString().strip());
        } catch (NumberFormatException e) {
            throw new DomainException("INVALID_ARGUMENT", name + " must be a number");
        }
    }

    public Long requiredId(String name) {
        Long v = id(name);
        if (v == null) throw missing(name);
        return v;
    }

    public Boolean requiredBool(String name) {
        Object v = values.get(name);
        if (v instanceof Boolean b) return b;
        if (v != null && ("true".equalsIgnoreCase(v.toString()) || "false".equalsIgnoreCase(v.toString()))) {
            return Boolean.parseBoolean(v.toString());
        }
        throw v == null ? missing(name) : new DomainException("INVALID_ARGUMENT", name + " must be true or false");
    }

    public Integer integer(String name) {
        Long v = id(name);
        if (v == null) return null;
        if (v < Integer.MIN_VALUE || v > Integer.MAX_VALUE) {
            throw new DomainException("INVALID_ARGUMENT", name + " is out of range");
        }
        return v.intValue();
    }

    public boolean bool(String name, boolean fallback) {
        return values.get(name) == null ? fallback : requiredBool(name);
    }

    /** An array of objects, each read with the same typed accessors; empty when absent. */
    @SuppressWarnings("unchecked")
    public List<McpArgs> objects(String name) {
        Object v = values.get(name);
        if (v == null) return List.of();
        if (!(v instanceof List<?> list)) throw new DomainException("INVALID_ARGUMENT", name + " must be an array");
        return list.stream().map(item -> {
            if (!(item instanceof Map<?, ?> map)) {
                throw new DomainException("INVALID_ARGUMENT", "Each item of " + name + " must be an object");
            }
            return new McpArgs((Map<String, Object>) map);
        }).toList();
    }

    /** An array of whole numbers; empty when absent. */
    public List<Long> ids(String name) {
        Object v = values.get(name);
        if (v == null) return List.of();
        if (!(v instanceof List<?> list)) throw new DomainException("INVALID_ARGUMENT", name + " must be an array");
        return list.stream().map(item -> new McpArgs(Map.of("value", item)).requiredId("value")).toList();
    }

    /** An object whose values are arrays of strings; empty when absent. */
    public Map<String, List<String>> stringLists(String name) {
        Object v = values.get(name);
        if (v == null) return Map.of();
        if (!(v instanceof Map<?, ?> map)) throw new DomainException("INVALID_ARGUMENT", name + " must be an object");
        Map<String, List<String>> result = new java.util.LinkedHashMap<>();
        map.forEach((key, value) -> {
            if (!(value instanceof List<?> list)) {
                throw new DomainException("INVALID_ARGUMENT", name + "." + key + " must be an array of ids");
            }
            result.put(String.valueOf(key), list.stream().map(String::valueOf).toList());
        });
        return result;
    }

    private static DomainException missing(String name) {
        return new DomainException("INVALID_ARGUMENT", "Missing argument: " + name);
    }
}
