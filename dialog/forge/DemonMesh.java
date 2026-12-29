package cn.songxu.verity.display;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

/**
 * Simplify one bone in local space. Input is Verity 6.0's baked XYZ/UV/normal
 * with triangles stored as ABC-A quads. Never move vertices across bones.
 */
final class DemonMesh {
    private record Point(float x, float y, float z) {}
    private final float[] data;
    // Per live triangle corner: welded position id, source float offset, adjacency link.
    private final int[] id, src, next, first;
    private final boolean[] pinned, touched;
    private final long[] candidates;
    private int count;

    static float[][] levels(float[] input) {
        if (input == null || input.length < 32 * 64 || input.length > 32 * 6000
                || input.length % 32 != 0) return null;
        for (float x : input) if (!Float.isFinite(x)) return null;
        for (int i = 0; i < input.length; i += 32)
            if (!Arrays.equals(input,i,i+8,input,i+24,i+32)) return null;
        DemonMesh mesh = new DemonMesh(input);
        int faces = input.length / 32;
        return new float[][]{mesh.reduce(faces/2, .055f), mesh.reduce(faces/4, .095f),
                             mesh.reduce(faces/10, .16f)};
    }

    private DemonMesh(float[] input) {
        data = input;
        count = input.length / 32 * 3;
        id = new int[count];
        src = new int[count];
        next = new int[count];
        candidates = new long[count];
        Map<Point,Integer> ids = new HashMap<>();
        for (int i = 0; i < count; i++) {
            int p = src[i] = (i / 3 * 4 + i % 3) * 8;
            Point point = new Point(data[p],data[p+1],data[p+2]);
            Integer index = ids.get(point);
            if (index == null) {
                index = ids.size();
                ids.put(point, index);
            }
            id[i] = index;
        }
        first = new int[ids.size()];
        pinned = new boolean[first.length];
        touched = new boolean[first.length];
        link();
        // Pin both ends of open or non-manifold edges, including bone joins.
        for (int i = 0; i < count; i++) {
            int a = id[i], b = id[after(i)];
            int same = 0, reverse = 0;
            for (int k = first[a]; k >= 0; k = next[k]) {
                if (id[after(k)] == b) same++;
                if (id[before(k)] == b) reverse++;
            }
            if (same != 1 || reverse != 1 || a == b) pinned[a] = pinned[b] = true;
        }
    }

    private static int after(int i) { return i % 3 == 2 ? i-2 : i+1; }
    private static int before(int i) { return i % 3 == 0 ? i+2 : i-1; }
    private void link() {
        Arrays.fill(first,-1);
        for (int i = 0; i < count; i++) {
            next[i] = first[id[i]];
            first[id[i]] = i;
        }
    }

    private static float square(float x) { return x*x; }
    private float delta(int a, int b) {
        return square(data[a]-data[b]) + square(data[a+1]-data[b+1]) + square(data[a+2]-data[b+2]);
    }

    private float[] reduce(int goal, float limit) {
        for (int pass = 0; pass < 16 && count / 3 > goal; pass++) {
            if (Thread.currentThread().isInterrupted()) return data;
            link();
            Arrays.fill(touched,false);
            int n = 0;
            for (int i = 0; i < count; i++) {
                if (pinned[id[i]]) continue;
                int a = src[i], b = src[after(i)];
                float distance = delta(a,b);
                if (distance > limit*limit) continue;
                // Prefer short edges on flat patches. Preserve sharp silhouettes.
                float cost = distance * (1 + 8 * delta(a+5,b+5));
                candidates[n++] = ((long)Float.floatToIntBits(cost) << 32) | i;
            }
            Arrays.sort(candidates,0,n);
            int removed = 0;
            for (int i = 0; i < n && count / 3 - removed >= goal + 2; i++) {
                int edge = (int)candidates[i];
                int a = id[edge], b = id[after(edge)];
                if (a == b || touched[a] || touched[b]) continue;
                if (collapse(edge,a,b)) removed += 2;
            }
            if (removed == 0) break;
            int out = 0;
            for (int i = 0; i < count; i += 3) {
                if (id[i] == id[i+1] || id[i+1] == id[i+2] || id[i] == id[i+2]) continue;
                for (int k = i; k < i+3; k++) {
                    id[out] = id[k];
                    src[out++] = src[k];
                }
            }
            if (out != count - removed * 3) throw new IllegalStateException("Invalid contraction");
            count = out;
        }
        float[] result = new float[count / 3 * 32];
        for (int i = 0, p = 0; i < count; i += 3, p += 32) {
            for (int j = 0; j < 3; j++) System.arraycopy(data,src[i+j],result,p+8*j,8);
            System.arraycopy(data,src[i],result,p+24,8);
        }
        return result;
    }

    private boolean sameUV(int a, int b) {
        return data[a+3] == data[b+3] && data[a+4] == data[b+4];
    }

    // Collapse A onto the existing B. The two incident faces identify the UV
    // on each side of a seam. Reject ambiguous or unrepresented texture islands.
    private boolean collapse(int edge, int a, int b) {
        int opposite = -1;
        for (int k = first[a]; k >= 0; k = next[k]) {
            if (id[before(k)] == b) opposite = k;
        }
        if (opposite < 0) return false;
        int l = id[before(edge)], r = id[after(opposite)];
        if (l == r) return false;
        int a1 = src[edge], a2 = src[opposite], b1 = src[after(edge)], b2 = src[before(opposite)];
        if (sameUV(a1,a2) && !sameUV(b1,b2)) return false;
        for (int k = first[a]; k >= 0; k = next[k]) {
            int j = after(k), h = before(k);
            int x = id[j], y = id[h];
            if (x == b || y == b) continue;
            if (x != l && x != r && adjacent(b,x)) return false;
            if ((x == l && y == r || x == r && y == l) && adjacent(l,r)) return false;
            int target = sameUV(src[k],a1) ? b1 : sameUV(src[k],a2) ? b2 : -1;
            if (target < 0 || !preservesFace(src[k],target,src[j],src[h])) return false;
        }
        // Disjoint one-rings per pass keep adjacency valid until the next link().
        for (int k = first[a]; k >= 0; k = next[k]) {
            touched[id[after(k)]] = touched[id[before(k)]] = true;
            id[k] = b;
            src[k] = sameUV(src[k],a1) ? b1 : b2;
        }
        touched[a] = touched[b] = true;
        return true;
    }

    private boolean adjacent(int b, int x) {
        for (int k = first[b]; k >= 0; k = next[k])
            if (id[after(k)] == x || id[before(k)] == x) return true;
        return false;
    }

    private boolean preservesFace(int a, int b, int p, int q) {
        float u = data[q+3]-data[p+3], v = data[q+4]-data[p+4];
        float uvA = u*(data[a+4]-data[p+4]) - v*(data[a+3]-data[p+3]);
        float uvB = u*(data[b+4]-data[p+4]) - v*(data[b+3]-data[p+3]);
        if (uvA != 0 && uvA*uvB <= 0) return false;
        float x = data[q]-data[p], y = data[q+1]-data[p+1], z = data[q+2]-data[p+2];
        float ax = data[a]-data[p], ay = data[a+1]-data[p+1], az = data[a+2]-data[p+2];
        float bx = data[b]-data[p], by = data[b+1]-data[p+1], bz = data[b+2]-data[p+2];
        float hx = y*az-z*ay, hy = z*ax-x*az, hz = x*ay-y*ax;
        float kx = y*bz-z*by, ky = z*bx-x*bz, kz = x*by-y*bx;
        float dot = hx*kx+hy*ky+hz*kz;
        return dot > 0 && dot*dot >= .5f*(hx*hx+hy*hy+hz*hz)*(kx*kx+ky*ky+kz*kz);
    }
}
