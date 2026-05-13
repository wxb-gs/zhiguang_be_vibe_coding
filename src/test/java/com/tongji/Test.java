package com.tongji;

import java.util.ArrayList;
import java.util.List;
// import java.util.Map;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
// import com.fasterxml.jackson.databind.ObjectMapper;

public class Test {
    // private static final ObjectMapper MAPPER = new ObjectMapper();

    // static List<String> getAllKeys(Object obj) {
    // List<String> ans = new ArrayList<>();
    // if (obj instanceof Map) {
    // Map<?, ?> tmObj = (Map<?, ?>) obj;
    // for (Object key : tmObj.keySet()) {
    // String keyStr = key.toString();
    // ans.add(keyStr);
    // List<String> innerList = getAllKeys(tmObj.get(key));
    // if (innerList != null && !innerList.isEmpty()) {
    // ans.addAll(innerList);
    // }
    // }
    // }
    // return ans;
    // }

    public static void main(String[] args) throws Exception {
        String str = "{\"name\":\"张三\",\"age\":20, \"obj\":{\"key1\": [\"3\",\"2\"]}}";
        // Map<String, Object> jsonObject = MAPPER.readValue(str, Map.class);
        // List<String> keys = getAllKeys(jsonObject);
        List<String> ans = new ArrayList<>();
        Pattern pattern = Pattern.compile("\"[^\"]+\"\\s*:");
        Matcher matcher = pattern.matcher(str);
        while (matcher.find()) {
            String tm = matcher.group(); 
            ans.add(tm.substring(1, tm.length() - 2));
        }
        System.out.print("[");
        for (String tmStr : ans) {
            System.out.print(tmStr);
            System.out.print(",");
        }
        System.out.print("]");
    }
}
