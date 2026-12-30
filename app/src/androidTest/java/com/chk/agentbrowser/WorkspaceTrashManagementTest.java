package com.chk.agentbrowser;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import java.io.IOException;
import java.util.HashSet;
import java.util.UUID;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public final class WorkspaceTrashManagementTest {
    private static JSONArray rows(int n) throws Exception {
        JSONArray rows = new JSONArray();
        for (int i = 0; i < n; i++) rows.put(new JSONObject()
                .put("id", UUID.randomUUID().toString()).put("path", "Images/exemple-" + i + ".jpg")
                .put("present", i > 0).put("directory", false)
                .put("updated", 100000L - i).put("size", i == 0 ? -1L : 6000000000L));
        return rows;
    }
    @Test public void totalsBeyondFourGiBAndStablePagination() throws Exception {
        JSONArray rows = rows(209);
        HashSet<String> seen = new HashSet<>();
        JSONObject args = new JSONObject().put("limit", 100);
        int next = 0;
        while (next >= 0) {
            JSONObject page = WorkspaceTrash.inspect(rows, args.put("offset", next));
            assertEquals(209, page.getInt("total"));
            assertEquals(208 * 6000000000L, page.getLong("total_bytes"));
            assertEquals(1, page.getInt("unknown_sizes"));
            assertTrue(page.getBoolean("local_confirmation_required"));
            JSONArray items = page.getJSONArray("items");
            assertTrue(items.length() > 0 && items.length() <= 100);
            for (int i=0; i<items.length(); i++) assertTrue(seen.add(items.getJSONObject(i).getString("id")));
            args.put("snapshot", page.getString("snapshot"));
            int end = page.getInt("next_offset");
            assertTrue(end == -1 || end == next + items.length());
            next = end;
        }
        assertEquals(209, seen.size());
        JSONArray legacy=WorkspaceTrash.legacy(rows);
        assertEquals(209,legacy.getJSONObject(0).getInt("total_count"));
        assertEquals(208 * 6000000000L,legacy.getJSONObject(0).getLong("total_bytes"));
        assertEquals(legacy.length(),legacy.getJSONObject(0).getInt("next_offset"));
        assertEquals(0,WorkspaceTrash.legacy(rows(0)).length());
        assertEquals(Long.MAX_VALUE, WorkspaceTrash.addBytes(Long.MAX_VALUE-1,200));
    }
    @Test public void invalidAndStaleSelectionsRejectedBeforeLaunch() throws Exception {
        JSONArray rows=rows(3);
        String id=rows.getJSONObject(1).getString("id"), token=WorkspaceTrash.snapshot(rows);
        JSONObject request=new JSONObject().put("snapshot",token).put("ids",new JSONArray().put(id));
        assertTrue(WorkspaceTrash.plan(rows,request).ids.contains(id));
        JSONObject all=new JSONObject().put("snapshot",token).put("all",true);
        assertEquals(3,WorkspaceTrash.plan(rows,all).ids.size());
        try{WorkspaceTrash.plan(rows, request.put("all",true));fail();}catch(IOException expected){}
        request.remove("all");
        request.getJSONArray("ids").put(id);
        try{WorkspaceTrash.plan(rows, request);fail();}catch(IOException expected){}
        rows.getJSONObject(1).put("size",400);
        try{WorkspaceTrash.plan(rows, all);fail();}catch(IOException expected){}
        try{WorkspaceTrash.inspect(rows,all);fail();}catch(IOException expected){}
    }
}
