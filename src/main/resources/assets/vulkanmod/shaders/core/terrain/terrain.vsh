#version 460

#include "fog.glsl"

layout (binding = 0) uniform UniformBufferObject {
    mat4 MVP;
};

layout (push_constant) uniform pushConstant {
    vec3 ModelOffset;
};

layout (location = 0) out vec4 vertexColor;
layout (location = 1) out vec2 texCoord0;
layout (location = 2) out float vertexDistance;

#define COMPRESSED_VERTEX

#ifdef COMPRESSED_VERTEX
    layout (location = 0) in ivec4 Position;
    layout (location = 1) in uvec2 UV0;
    layout (location = 2) in vec4 PackedColor;
#else
    layout (location = 0) in vec3 Position;
    layout (location = 1) in vec4 Color;
    layout (location = 2) in vec2 UV0;
    layout (location = 3) in ivec2 UV2;
    layout (location = 4) in vec3 Normal;
#endif

const float UV_INV = 1.0 / 32768.0;
const vec3 POSITION_INV = vec3(1.0 / 2048.0);
const vec3 POSITION_OFFSET = vec3(4.0);

// Same lightmap sampler block.vsh uses. The batched terrain path packs the
// 1.12.2 lightmap coordinate into Position.a as (block << 4) | (sky << 12)
// (see CompressedVertexBuilder.light). Sample the REAL lightmap texture that
// EntityRenderer.updateLightmap regenerates every frame instead of trying to
// reconstruct its formula: the analytic approximation doubled the torch term
// (brightness_table(block) * 1.5) and multiplied the sun factor twice, so
// terrain came out uniformly brighter than vanilla (and could not reproduce
// night / weather / dimension-specific maps at all).
// binding 3 is the sampler slot VTextureSelector publishes the lightmap at;
// terrain_earlyz.json already reserves the same slot.
layout (binding = 3) uniform sampler2D Sampler2;

vec4 getVertexPosition() {
    vec3 baseOffset = bitfieldExtract(ivec3(gl_InstanceIndex) >> ivec3(0, 16, 8), 0, 8);

    #ifdef COMPRESSED_VERTEX
        return vec4(fma(Position.xyz, POSITION_INV, ModelOffset + baseOffset), 1.0);
    #else
        return vec4(Position.xyz + baseOffset, 1.0);
    #endif
}

void main() {
    vec4 pos = getVertexPosition();
    gl_Position = MVP * pos;

    vertexDistance = fog_distance(pos.xyz, 0);
    vec4 Color = PackedColor;
    // Recover the 16x16 lightmap texel from the packed light. UV2 in the
    // uncompressed path is (block * 16, sky * 16) with the vanilla texture
    // matrix translating +8 and scaling 1/256, i.e. (texel + 0.5) / 16 here.
    // Only RGB is modulated: the lightmap's alpha is 0 in 1.12.2 and folding
    // it in would fail the fragment shader's alpha-cutout test.
    uint packed = uint(Position.a);
    ivec2 lm = ivec2(bitfieldExtract(packed, 4, 4), bitfieldExtract(packed, 12, 4));
    vec3 light = texture(Sampler2, (vec2(lm) + 0.5) / 16.0).rgb;
    vertexColor = vec4(Color.rgb * light, Color.a);

    texCoord0 = UV0 * UV_INV;
}