#pragma once

#include <Windows.h>
#include "WickedEngine.h"
#include <algorithm>
#include <cmath>
#include <string>

namespace Drift {

class HudText {
    wi::graphics::Texture texture;
    std::string currentText;
    int currentHeight=0;

    bool update(const std::string& text,int height){
        if(texture.IsValid()&&currentText==text&&currentHeight==height)return true;

        std::wstring wide;
        wi::helper::StringConvert(text,wide);
        HDC dc=CreateCompatibleDC(nullptr);
        if(!dc)return false;
        HFONT font=CreateFontW(-height,0,0,0,FW_NORMAL,FALSE,FALSE,FALSE,DEFAULT_CHARSET,
                               OUT_DEFAULT_PRECIS,CLIP_DEFAULT_PRECIS,ANTIALIASED_QUALITY,DEFAULT_PITCH,L"Segoe UI");
        if(!font){DeleteDC(dc);return false;}

        HGDIOBJ oldFont=SelectObject(dc,font);
        SIZE extent{};
        GetTextExtentPoint32W(dc,wide.c_str(),int(wide.size()),&extent);
        BITMAPINFO bitmapInfo{};
        bitmapInfo.bmiHeader.biSize=sizeof(BITMAPINFOHEADER);
        bitmapInfo.bmiHeader.biWidth=extent.cx+4;
        bitmapInfo.bmiHeader.biHeight=-(extent.cy+4);
        bitmapInfo.bmiHeader.biPlanes=1;
        bitmapInfo.bmiHeader.biBitCount=32;
        bitmapInfo.bmiHeader.biCompression=BI_RGB;
        void* bits=nullptr;
        HBITMAP bitmap=CreateDIBSection(dc,&bitmapInfo,DIB_RGB_COLORS,&bits,nullptr,0);
        bool uploaded=false;
        if(bitmap&&bits){
            const uint32_t width=uint32_t(bitmapInfo.bmiHeader.biWidth);
            const uint32_t rows=uint32_t(-bitmapInfo.bmiHeader.biHeight);
            HGDIOBJ oldBitmap=SelectObject(dc,bitmap);
            auto* pixels=static_cast<uint32_t*>(bits);
            const size_t count=size_t(width)*rows;
            std::fill_n(pixels,count,0u);
            SetTextColor(dc,RGB(255,255,255));
            SetBkMode(dc,TRANSPARENT);
            TextOutW(dc,2,2,wide.c_str(),int(wide.size()));
            GdiFlush();
            for(size_t i=0;i<count;++i){
                const uint32_t alpha=pixels[i]&255u;
                // White glyph coverage in premultiplied RGBA for Wicked's image compositor.
                pixels[i]=alpha*0x01010101u;
            }
            wi::graphics::Texture updated;
            uploaded=wi::texturehelper::CreateTexture(updated,pixels,width,rows,wi::graphics::Format::R8G8B8A8_UNORM);
            if(uploaded){
                texture=std::move(updated);
                currentText=text;
                currentHeight=height;
            }
            SelectObject(dc,oldBitmap);
        }
        if(bitmap)DeleteObject(bitmap);
        SelectObject(dc,oldFont);
        DeleteObject(font);
        DeleteDC(dc);
        return uploaded;
    }

public:
    void draw(const std::string& text,float x,float y,int height,const wi::Canvas& canvas,
              bool hdr,float hdrScaling,wi::graphics::CommandList cmd){
        if(text.empty())return;
        const float dpi=canvas.GetDPIScaling();
        if(!update(text,std::max(1,int(std::lround(float(height)*dpi)))))return;
        const float naturalWidth=float(texture.desc.width)/dpi;
        const float availableWidth=std::max(1.f,canvas.GetLogicalWidth()-x-12.f);
        const float fit=std::min(1.f,availableWidth/naturalWidth);
        wi::image::Params image(x+1,y+1,naturalWidth*fit,float(texture.desc.height)*fit/dpi);
        image.blendFlag=wi::enums::BLENDMODE_PREMULTIPLIED;
        image.quality=wi::image::QUALITY_LINEAR;
        if(hdr)image.enableLinearOutputMapping(hdrScaling);
        image.color={0,0,0,.9f};
        wi::image::Draw(&texture,image,cmd);
        image.pos={x,y,0};
        image.color={1.f,.98f,.91f,1.f};
        wi::image::Draw(&texture,image,cmd);
    }
};

}
