uniform sampler2D DepthSampler;
uniform sampler2D CutoutDepthSampler;
uniform sampler2D SceneDepthSampler;
uniform mat4 InverseViewProjection;
uniform vec3 CameraPosition;
uniform float MinRenderDistance;
uniform int GridStyle;
uniform vec3 GridCore;
uniform vec3 GridGlow;
uniform float GridOpacity;
uniform vec2 ScreenSize;
uniform float CycleAge;
uniform float Disconnect;

uniform vec3 CurrentOrigin;
uniform vec3 CurrentForward;
uniform vec3 CurrentRight;
uniform vec3 CurrentUp;
uniform float CurrentRange;
uniform float CurrentHorizontalSector;
uniform float CurrentVerticalSector;
uniform int CurrentType;

uniform vec3 PreviousOrigin;
uniform vec3 PreviousForward;
uniform vec3 PreviousRight;
uniform vec3 PreviousUp;
uniform float PreviousRange;
uniform float PreviousHorizontalSector;
uniform float PreviousVerticalSector;
uniform int PreviousType;

layout(location = 0) out vec4 fragColor;

const float DEG = 57.2957795131;

vec3 reconstructWorldPosition(vec2 uv, float depth) {
    vec4 relative = InverseViewProjection
        * vec4(uv * 2.0 - 1.0, depth * 2.0 - 1.0, 1.0);
    return CameraPosition + relative.xyz / max(abs(relative.w), 0.000001);
}

bool selectSonarSurface(vec2 uv, float opaqueDepth,
                        out vec3 worldPosition) {
    float cutoutDepth = texture(CutoutDepthSampler, uv).r;
    float sceneDepth = texture(SceneDepthSampler, uv).r;
    // A solid surface between the camera and this pane cannot receive its projection.
    if (sceneDepth + 0.000001 < gl_FragCoord.z) return false;
    bool hasOpaque = opaqueDepth < 0.999999;
    bool hasCutout = cutoutDepth < 0.999999;
    bool hasScene = sceneDepth < 0.999999;

    vec3 cutoutPosition = vec3(0.0);
    float cutoutRange = 1.0e30;
    if (hasCutout) {
        cutoutPosition = reconstructWorldPosition(uv, cutoutDepth);
        cutoutRange = distance(cutoutPosition, CameraPosition);
    }

    // Geometry which is closer than the completed main-world terrain appeared
    // later in Sable's transformed sublevel pass. Project the grid onto it.
    if (hasScene) {
        vec3 scenePosition = reconstructWorldPosition(uv, sceneDepth);
        float sceneRange = distance(scenePosition, CameraPosition);
        if (!hasCutout || sceneRange + 0.04 < cutoutRange) {
            worldPosition = scenePosition;
            return true;
        }
    }

    if (!hasOpaque) {
        return false;
    }
    worldPosition = reconstructWorldPosition(uv, opaqueDepth);
    float opaqueRange = distance(worldPosition, CameraPosition);

    // A nearer surface that already existed in the main-world cutout pass is
    // vegetation, not a Sable construction.
    return !hasCutout || cutoutRange + 0.04 >= opaqueRange;
}

bool insideVolume(vec3 worldPosition, vec3 origin,
                  vec3 forwardAxis, vec3 rightAxis, vec3 upAxis,
                  float range, float horizontalSector, float verticalSector,
                  int sonarType) {
    vec3 relative = worldPosition - origin;
    float distanceToSonar = length(relative);
    if (distanceToSonar > range) {
        return false;
    }
    if (distanceToSonar < 0.00001) {
        return true;
    }

    vec3 forward = normalize(forwardAxis);
    vec3 right = normalize(rightAxis);
    vec3 up = normalize(upAxis);
    float projectedForward = dot(relative, forward);
    float projectedSide = dot(relative, right);
    float projectedUp = dot(relative, up);
    float horizontalLength = length(vec2(projectedForward, projectedSide));

    // Mechanical imaging sonar scans all azimuths around its up axis.
    if (sonarType == 1) {
        if (horizontalLength < 0.00001) {
            return false;
        }
        float elevation = abs(atan(projectedUp, horizontalLength) * DEG);
        return elevation <= verticalSector * 0.5;
    }

    // Each wet side-scan face already has its own origin and pitched, rolled basis.

    if (horizontalLength < 0.00001) {
        return false;
    }
    float yaw = atan(abs(projectedSide), projectedForward) * DEG;
    float pitch = atan(projectedUp, horizontalLength) * DEG;
    return yaw <= horizontalSector * 0.5
        && abs(pitch) <= verticalSector * 0.5;
}

float revealAt(float normalizedDistance) {
    float progress = clamp(CycleAge, 0.0, 80.0) / 80.0;
    float front = smoothstep(0.0, 1.0, progress);
    if (front >= 1.0) {
        return 1.0;
    }
    return 1.0 - smoothstep(front, min(1.0, front + 0.08),
                            normalizedDistance);
}

vec2 surfaceCoordinates(vec3 worldPosition, vec3 normal) {
    vec3 axis = abs(normal);
    if (axis.x >= axis.y && axis.x >= axis.z) {
        return vec2(worldPosition.z, worldPosition.y);
    }
    if (axis.y >= axis.z) {
        return vec2(worldPosition.x, worldPosition.z);
    }
    return vec2(worldPosition.x, worldPosition.y);
}

float periodicLine(float coordinate, float halfWidth) {
    float distanceToLine = abs(fract(coordinate) - 0.5);
    float antiAlias = max(fwidth(coordinate) * 0.85, 0.0005);
    return 1.0 - smoothstep(halfWidth, halfWidth + antiAlias, distanceToLine);
}

vec2 warpGrid(vec2 position) {
    // Continuous periodic domain warping keeps the mesh fixed in world space,
    // while avoiding the appearance of a perfectly uniform triangle mask.
    vec2 first = vec2(
        sin(position.y * 2.17 + sin(position.x * 0.71)),
        sin(position.x * 1.83 - sin(position.y * 0.63))
    );
    vec2 second = vec2(
        sin((position.x + position.y) * 0.91),
        sin((position.x - position.y) * 1.07)
    );
    return position + first * 0.105 + second * 0.045;
}

vec2 triangleMesh(vec2 worldUv) {
    // About two blocks per main cell: visibly larger triangles than the old
    // per-block CPU mesh. All inputs are world coordinates, so adjacent blocks
    // share exactly the same vertices and the pattern never swims with camera.
    vec2 p = worldUv / 1.85;
    float familyA = p.x;
    float familyB = dot(p, vec2(0.5, 0.86602540378));
    float familyC = dot(p, vec2(-0.5, 0.86602540378));

    float core = max(periodicLine(familyA, 0.012),
                 max(periodicLine(familyB, 0.012),
                     periodicLine(familyC, 0.012)));
    float glow = max(periodicLine(familyA, 0.052),
                 max(periodicLine(familyB, 0.052),
                     periodicLine(familyC, 0.052)));
    return vec2(core, glow);
}

vec2 wavyLines(vec2 worldUv) {
    // This is the original sonar-glass pattern. Keep its scale and warp exact
    // so existing clients retain the same appearance by default.
    vec2 p = warpGrid(worldUv / 1.85);
    float familyA = p.x;
    float familyB = dot(p, vec2(0.5, 0.86602540378));
    float familyC = dot(p, vec2(-0.5, 0.86602540378));

    float core = max(periodicLine(familyA, 0.012),
                 max(periodicLine(familyB, 0.012),
                     periodicLine(familyC, 0.012)));
    float glow = max(periodicLine(familyA, 0.052),
                 max(periodicLine(familyB, 0.052),
                     periodicLine(familyC, 0.052)));
    return vec2(core, glow);
}

float segmentDistance(vec2 point, vec2 start, vec2 end) {
    vec2 segment = end - start;
    float along = clamp(dot(point - start, segment)
        / max(dot(segment, segment), 0.000001), 0.0, 1.0);
    return length(point - (start + segment * along));
}

vec2 nearestHexCenter(vec2 point, float radius) {
    const float SQRT_THREE = 1.73205080757;
    float q = (2.0 / 3.0 * point.x) / radius;
    float r = (-point.x / 3.0 + SQRT_THREE * point.y / 3.0)
        / radius;
    float s = -q - r;
    float roundedQ = round(q);
    float roundedR = round(r);
    float roundedS = round(s);
    float qDifference = abs(roundedQ - q);
    float rDifference = abs(roundedR - r);
    float sDifference = abs(roundedS - s);
    if (qDifference > rDifference && qDifference > sDifference) {
        roundedQ = -roundedR - roundedS;
    } else if (rDifference > sDifference) {
        roundedR = -roundedQ - roundedS;
    }
    return vec2(radius * 1.5 * roundedQ,
        radius * SQRT_THREE * (roundedR + roundedQ * 0.5));
}

vec2 isometricCubes(vec2 worldUv) {
    const float HEX_RADIUS = 0.72;
    const float HALF_SQRT_THREE = 0.86602540378;
    vec2 point = worldUv / 1.85;
    vec2 local = point - nearestHexCenter(point, HEX_RADIUS);
    vec2 v0 = vec2(HEX_RADIUS, 0.0);
    vec2 v1 = vec2(HEX_RADIUS * 0.5,
        HEX_RADIUS * HALF_SQRT_THREE);
    vec2 v2 = vec2(-HEX_RADIUS * 0.5,
        HEX_RADIUS * HALF_SQRT_THREE);
    vec2 v3 = vec2(-HEX_RADIUS, 0.0);
    vec2 v4 = vec2(-HEX_RADIUS * 0.5,
        -HEX_RADIUS * HALF_SQRT_THREE);
    vec2 v5 = vec2(HEX_RADIUS * 0.5,
        -HEX_RADIUS * HALF_SQRT_THREE);

    float edge = segmentDistance(local, v0, v1);
    edge = min(edge, segmentDistance(local, v1, v2));
    edge = min(edge, segmentDistance(local, v2, v3));
    edge = min(edge, segmentDistance(local, v3, v4));
    edge = min(edge, segmentDistance(local, v4, v5));
    edge = min(edge, segmentDistance(local, v5, v0));
    edge = min(edge, segmentDistance(local, vec2(0.0), v1));
    edge = min(edge, segmentDistance(local, vec2(0.0), v3));
    edge = min(edge, segmentDistance(local, vec2(0.0), v5));

    float antiAlias = max(fwidth(edge) * 0.85, 0.0005);
    float core = 1.0 - smoothstep(0.012, 0.012 + antiAlias, edge);
    float glow = 1.0 - smoothstep(0.052, 0.052 + antiAlias, edge);
    return vec2(core, glow);
}

// Thin one-block reference lines. Every fourth line is prominent and the crosses
// remain fixed on the terrain, even when the viewer walks along the window.
vec2 surveyGrid(vec2 uv) {
    vec2 d = abs(fract(uv + 0.5) - 0.5);
    vec2 aa = clamp(fwidth(uv), vec2(0.001), vec2(0.09));
    vec2 fine = 1.0 - smoothstep(vec2(0.006), vec2(0.006) + aa, d);
    vec2 dm = abs(fract(uv * 0.25 + 0.5) - 0.5) * 4.0;
    vec2 major = 1.0 - smoothstep(vec2(0.014), vec2(0.014) + aa, dm);
    vec2 halo = 1.0 - smoothstep(vec2(0.028), vec2(0.064) + aa, dm);
    float crossMark = max(fine.x * (1.0 - smoothstep(0.07, 0.10, d.y)),
                          fine.y * (1.0 - smoothstep(0.07, 0.10, d.x)));
    float core = max(max(major.x, major.y), max(crossMark, max(fine.x, fine.y) * 0.36));
    return vec2(core, max(halo.x, halo.y) * 0.75);
}

// True slant range from the transmitting head, with a bright line every ten blocks.
vec2 rangeRings(float metres, vec2 uv) {
    float aa = clamp(fwidth(metres), 0.002, 0.12);
    float minor = abs(fract(metres * 0.5 + 0.5) - 0.5) * 2.0;
    float major = abs(fract(metres * 0.1 + 0.5) - 0.5) * 10.0;
    float core = max(0.68 * (1.0 - smoothstep(0.012, 0.012 + aa, minor)),
                     1.0 - smoothstep(0.032, 0.032 + aa, major));
    float glow = 1.0 - smoothstep(0.028, 0.090 + aa, minor);
    // Reference dots keep a flat surface readable between adjacent rings.
    float dotRadius = length(fract(uv + 0.5) - 0.5);
    float dots = 1.0 - smoothstep(0.017, 0.017 + min(0.05, length(fwidth(uv))), dotRadius);
    return vec2(max(core, dots * 0.80), glow);
}

vec2 gridPattern(vec2 worldUv, float metres) {
    if (GridStyle == 3) return surveyGrid(worldUv);
    if (GridStyle == 4) return rangeRings(metres, worldUv);
    if (GridStyle == 0) return triangleMesh(worldUv);
    if (GridStyle == 2) return isometricCubes(worldUv);
    return wavyLines(worldUv);
}

void main() {
    vec2 uv = gl_FragCoord.xy / ScreenSize;
    float depth = texture(DepthSampler, uv).r;
    vec3 worldPosition;
    if (!selectSonarSurface(uv, depth, worldPosition)) discard;
    if (distance(worldPosition, CameraPosition) < MinRenderDistance) {
        discard;
    }
    bool inCurrent = insideVolume(worldPosition, CurrentOrigin,
        CurrentForward, CurrentRight, CurrentUp, CurrentRange,
        CurrentHorizontalSector, CurrentVerticalSector, CurrentType);
    bool inPrevious = insideVolume(worldPosition, PreviousOrigin,
        PreviousForward, PreviousRight, PreviousUp, PreviousRange,
        PreviousHorizontalSector, PreviousVerticalSector, PreviousType);
    if (!inCurrent && !inPrevious) {
        discard;
    }

    float currentDistance = clamp(
        length(worldPosition - CurrentOrigin) / max(CurrentRange, 0.0001),
        0.0, 1.0);
    float reveal = revealAt(currentDistance);
    float newAlpha = inCurrent ? reveal : 0.0;
    float oldDim = 1.0 - 0.7 * clamp(CycleAge / 10.0, 0.0, 1.0);
    float oldAlpha = inPrevious ? oldDim * (1.0 - reveal) : 0.0;
    float scanAlpha = max(newAlpha, oldAlpha) * Disconnect;
    if (scanAlpha < 0.003) {
        discard;
    }

    vec3 dx = dFdx(worldPosition);
    vec3 dy = dFdy(worldPosition);
    vec3 normal = normalize(cross(dx, dy));
    float metres = distance(worldPosition, inCurrent ? CurrentOrigin : PreviousOrigin);
    vec2 mesh = gridPattern(surfaceCoordinates(worldPosition, normal), metres);
    float lineAlpha = min(1.0, mesh.x * 0.92 + mesh.y * 0.24);
    float distanceFade = mix(1.0, 0.62, currentDistance);
    float alpha = lineAlpha * scanAlpha * distanceFade * GridOpacity;
    if (alpha < 0.003) {
        discard;
    }

    vec3 color = mix(GridGlow, GridCore, mesh.x);
    fragColor = vec4(color, alpha);
}
