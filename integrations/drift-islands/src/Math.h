
#pragma once
#include <cmath>
#include <algorithm>
namespace Drift {
struct float2 {
 float x,y; constexpr float2(float a=0):x(a),y(a){} constexpr float2(float a,float b):x(a),y(b){}
 float& operator[](int i){return i?y:x;} float operator[](int i)const{return i?y:x;}
 float2& operator+=(float2 b){x+=b.x;y+=b.y;return *this;} float2& operator-=(float2 b){x-=b.x;y-=b.y;return *this;}
 float2& operator*=(float b){x*=b;y*=b;return *this;}
};
inline float2 operator+(float2 a,float2 b){return a+=b;} inline float2 operator-(float2 a,float2 b){return a-=b;}
inline float2 operator-(float2 a){return {-a.x,-a.y};} inline float2 operator*(float2 a,float b){return a*=b;}
inline float2 operator*(float b,float2 a){return a*=b;} inline float2 operator/(float2 a,float2 b){return {a.x/b.x,a.y/b.y};}
struct float3 { float x,y,z; constexpr float3(float a=0):x(a),y(a),z(a){} constexpr float3(float a,float b,float c):x(a),y(b),z(c){}
 float3& operator+=(float3 b){x+=b.x;y+=b.y;z+=b.z;return *this;} float3& operator*=(float a){x*=a;y*=a;z*=a;return *this;}
};
inline float3 operator+(float3 a,float3 b){return a+=b;} inline float3 operator-(float3 a,float3 b){return {a.x-b.x,a.y-b.y,a.z-b.z};}
inline float3 operator*(float3 a,float b){return a*=b;} inline float3 operator*(float b,float3 a){return a*=b;}
inline float dot(float2 a,float2 b){return a.x*b.x+a.y*b.y;} inline float dot(float3 a,float3 b){return a.x*b.x+a.y*b.y+a.z*b.z;}
template<class V> float length(V a){return std::sqrt(dot(a,a));} template<class V> V normalize(V a){return a*(1.f/std::max(length(a),1e-7f));}
}
