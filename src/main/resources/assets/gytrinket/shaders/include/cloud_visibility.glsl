// Only the original terrain shader shades the surviving fragments. No scene depth writes.
// The camera and all positions below are relative to an integral 16-block section origin.
uniform sampler2D gyCloudCells;
uniform vec3 gyCloudEye;
uniform ivec3 gyCloudSize;
in vec4 gyCloudRay;

int gyCloudRead(int pointer) {
    return int(texelFetch(gyCloudCells, ivec2(pointer & 2047, pointer >> 11), 0).r);
}

int gyCloudIndex(ivec3 p) {
    return (p.x & 3) + 4 * (p.z & 3) + 16 * (p.y & 3);
}

// An empty section costs one fetch, homogeneous 4x4x4 tiles cost two.
// Positive values identify connected clouds. Negative values point to the 64 exact cells.
int gyCloudGroup(ivec3 p, out int stride) {
    ivec3 s = p >> 4;
    int base = gyCloudRead(s.x + gyCloudSize.x * (s.z + gyCloudSize.z * s.y));
    stride = 16;
    if (base == 0) return 0;
    int tile = gyCloudRead(base + gyCloudIndex(p >> 2));
    stride = 4;
    if (tile >= 0) return tile;
    stride = 1;
    return gyCloudRead(gyCloudIndex(p) - tile);
}

bool gyCloudHidden() {
    if (gyCloudSize.x == 0) return false;
    // Evaluate derivatives before any divergent branches, even at silhouettes.
    vec3 ray = gyCloudRay.xyz;
    vec3 axis = abs(cross(dFdx(ray), dFdy(ray)));
    if (gyCloudRay.w < 0.99) return false;

    // Start immediately outside the face, stepping back towards the eye. Locate
    // the owning voxel from the face normal, including at very grazing angles.
    vec3 hit = gyCloudEye + ray;
    ivec3 stepDir = ivec3(1) - 2 * ivec3(greaterThan(ray, vec3(0.0)));
    int a = axis.x >= axis.y ? 0 : 1;
    if (axis.z > axis[a]) a = 2;
    ivec3 normal = ivec3(0);
    normal[a] = stepDir[a];
    ivec3 cell = ivec3(floor(hit - vec3(normal)*0.5));
    if (any(lessThan(cell, ivec3(0))) || any(greaterThanEqual(cell, gyCloudSize * 16))) return false;
    int stride;
    int groupId = gyCloudGroup(cell, stride);
    if (groupId == 0) return false;

    ivec3 lo = ivec3(gyCloudRead(groupId), gyCloudRead(groupId + 1), gyCloudRead(groupId + 2));
    ivec3 hi = ivec3(gyCloudRead(groupId + 3), gyCloudRead(groupId + 4), gyCloudRead(groupId + 5));
    hit[a] = floor(hit[a] + 0.5);
    cell += normal;
    vec3 reciprocal = vec3(stepDir) / max(abs(ray), vec3(1e-7));
    ivec3 positive = max(stepDir, ivec3(0));
    ivec3 extent = hi - lo;
    int remaining = extent.x + extent.y + extent.z;
    for (int i = 0; i < remaining; ++i) {
        if (any(lessThan(cell, lo)) || any(greaterThanEqual(cell, hi))) return false;
        if (gyCloudGroup(cell, stride) == groupId) return true;
        // Advance to the first exit plane of the empty or unrelated tile.
        // A tied edge/corner crosses two or three planes at once.
        ivec3 corner = cell & ivec3(-stride);
        vec3 times = (vec3(corner + positive * stride) - hit) * reciprocal;
        float t = min(times.x, min(times.y, times.z));
        if (t >= 1.0) return false;
        cell = clamp(ivec3(floor(hit - ray * t)), corner, corner + (stride - 1));
        cell += stepDir * ivec3(lessThanEqual(times, vec3(t)));
    }
    return false;
}
