package org.annibale.firmware;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** The offsets-only recipe (firmware/recipe/S928BXXU6EZIF.json). Contains no Samsung firmware bytes. */
final class Recipe {
    String fw;
    String model;
    String region;
    String sha256;
    long packageSize;
    long fileSize;
    long deflateBit;
    long deflateOut;
    long fetchEnd;
    long lz4Start;
    long lz4Out;
    long lz4Span;
    int lz4Blocks;
    boolean lz4Linked;
    boolean lz4BlockChecksum;
    long vendor0;
    int vendorLen;
    final List<long[]> rawRanges = new ArrayList<>();
    final List<Fill> fills = new ArrayList<>();
    final List<Extent> extents = new ArrayList<>();

    static final class Fill {
        long voff;
        int len;
        String hex;
    }

    static final class Extent {
        long logical;
        int llen;
        long phys;
        int plen;
        boolean z;
        int skip;
    }

    @SuppressWarnings("unchecked")
    static Recipe parse(String text) {
        Map<String, Object> r = (Map<String, Object>) Json.parse(text);
        Recipe rc = new Recipe();
        rc.fw = (String) r.get("fw");
        rc.model = (String) r.get("model");
        rc.region = (String) r.get("region");
        rc.sha256 = (String) r.get("sha256");
        rc.packageSize = num(r.get("package_size"));
        rc.fileSize = num(r.get("file_size"));

        Map<String, Object> d = (Map<String, Object>) r.get("deflate");
        rc.deflateBit = num(d.get("bit"));
        rc.deflateOut = num(d.get("out"));
        rc.fetchEnd = num(d.get("fetch_end"));

        Map<String, Object> l4 = (Map<String, Object>) r.get("lz4");
        rc.lz4Start = num(l4.get("start"));
        rc.lz4Out = num(l4.get("out"));
        rc.lz4Span = num(l4.get("span"));
        rc.lz4Blocks = (int) num(l4.get("blocks"));
        rc.lz4Linked = Boolean.TRUE.equals(l4.get("linked"));
        rc.lz4BlockChecksum = Boolean.TRUE.equals(l4.get("block_checksum"));

        List<Object> v = (List<Object>) r.get("vendor_window");
        rc.vendor0 = num(v.get(0));
        rc.vendorLen = (int) num(v.get(1));

        for (Object o : (List<Object>) r.get("raw")) {
            List<Object> t = (List<Object>) o;
            rc.rawRanges.add(new long[]{num(t.get(0)), num(t.get(1)), num(t.get(2))});
        }
        Object fillObj = r.get("fill");
        if (fillObj instanceof List) {
            for (Object o : (List<Object>) fillObj) {
                List<Object> t = (List<Object>) o;
                Fill f = new Fill();
                f.voff = num(t.get(0));
                f.len = (int) num(t.get(1));
                f.hex = (String) t.get(2);
                rc.fills.add(f);
            }
        }
        for (Object o : (List<Object>) r.get("extents")) {
            Map<String, Object> m = (Map<String, Object>) o;
            Extent e = new Extent();
            e.logical = num(m.get("logical"));
            e.llen = (int) num(m.get("llen"));
            e.phys = num(m.get("phys"));
            e.plen = (int) num(m.get("plen"));
            Object z = m.get("z");
            e.z = Boolean.TRUE.equals(z) || (z instanceof Number && ((Number) z).intValue() != 0);
            Object skip = m.get("skip");
            e.skip = skip == null ? 0 : (int) num(skip);
            rc.extents.add(e);
        }
        return rc;
    }

    static long num(Object o) {
        if (o instanceof Long) return (Long) o;
        if (o instanceof Integer) return ((Integer) o).longValue();
        if (o instanceof Double) return ((Double) o).longValue();
        throw new IllegalArgumentException("not a number: " + o);
    }
}
