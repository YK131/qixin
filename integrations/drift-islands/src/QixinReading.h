#pragma once

#include "HudText.h"
#include <shellapi.h>
#include <array>
#include <filesystem>
#include <fstream>
#include <vector>

namespace Drift
{
class QixinReading
{
public:
    struct Quote {std::string text, source, explanation;};

    ~QixinReading(){if(desktopProcess)CloseHandle(desktopProcess);}

    void load()
    {
        std::ifstream input("Assets/QixinReading.txt");
        std::string line;
        if(!std::getline(input,line)||line!="QIXIN-READING-1")return;
        std::vector<Quote> loaded;
        while(std::getline(input,line)){
            if(!line.empty()&&line.back()=='\r')line.pop_back();
            const auto source=line.find('\t');
            if(source==std::string::npos)return;
            const auto explanation=line.find('\t',source+1);
            if(explanation==std::string::npos)return;
            loaded.push_back({line.substr(0,source),line.substr(source+1,explanation-source-1),
                line.substr(explanation+1)});
        }
        if(!input.eof())return;
        readings=std::move(loaded);
        const std::filesystem::path candidates[]={
            L"Qixin/run.bat",L"../qixin-app-v5/qixin-app/run.bat",
            L"../qixin-app-v5/qixin-app-v5/qixin-app/run.bat"
        };
        for(const auto& candidate:candidates){
            std::error_code error;
            if(std::filesystem::is_regular_file(candidate,error)){
                launcher=std::filesystem::absolute(candidate,error).lexically_normal();
                if(!error)break;
                launcher.clear();
            }
        }
    }

    bool available()const{return !readings.empty();}
    bool hasDesktop()const{return !launcher.empty();}
    void today()
    {
        if(!available())return;
        SYSTEMTIME t{};
        GetLocalTime(&t);
        const unsigned previous=t.wYear-1;
        constexpr unsigned monthStart[]={0,31,59,90,120,151,181,212,243,273,304,334};
        const bool leap=t.wYear%4==0&&(t.wYear%100!=0||t.wYear%400==0);
        const unsigned ordinal=365*previous+previous/4-previous/100+previous/400+
            monthStart[t.wMonth-1]+t.wDay+(leap&&t.wMonth>2);
        index=ordinal%readings.size();
    }

    void next(){if(available())index=(index+1)%readings.size();}
    const Quote& current()const{return readings[index];}

    const char* openDesktop()
    {
        if(!hasDesktop())return "未找到栖心桌面版。";
        if(desktopProcess){
            if(WaitForSingleObject(desktopProcess,0)==WAIT_TIMEOUT)return "栖心桌面版已打开。";
            CloseHandle(desktopProcess);
            desktopProcess=nullptr;
        }
        const auto directory=launcher.parent_path();
        SHELLEXECUTEINFOW shell{};
        shell.cbSize=sizeof(shell);
        shell.fMask=SEE_MASK_NOCLOSEPROCESS|SEE_MASK_FLAG_NO_UI;
        shell.lpVerb=L"open";
        shell.lpFile=launcher.c_str();
        shell.lpDirectory=directory.c_str();
        shell.nShow=SW_SHOWNORMAL;
        if(!ShellExecuteExW(&shell))return "栖心启动失败。可在栖心文件夹里运行 run.bat。";
        desktopProcess=shell.hProcess;
        return "正在打开栖心桌面版。";
    }

    void draw(const wi::Canvas& canvas,wi::graphics::CommandList cmd,bool hdr,float hdrScaling,
              const std::string& status)const
    {
        if(!available())return;
        const float width=std::min(620.f,std::max(160.f,canvas.GetLogicalWidth()-30.f));
        const float left=std::max(0.f,(canvas.GetLogicalWidth()-width)*.5f);
        const float margin=std::min(26.f,width*.08f);
        const float inner=width-2*margin;
        const int serif=width<380?17:22;
        const int body=width<380?14:17;
        // GDI can substitute a wider fallback font for CJK characters.
        const auto quoteLines=wrap(current().text,unsigned(inner/(serif*1.08f)),4);
        const auto bodyLines=wrap(current().explanation,unsigned(inner/(body*1.08f)),5);
        const float height=std::min(330.f,145.f+float(quoteLines.size())*(serif+6)+
            float(bodyLines.size())*(body+6)+(status.empty()?0.f:22.f));
        const float top=std::max(14.f,(canvas.GetLogicalHeight()-height)*.5f);
        const auto fill=[&](float x,float y,float w,float h,XMFLOAT4 color){
            wi::image::Draw(wi::texturehelper::getWhite(),wi::image::Params(x,y,w,h,color),cmd);
        };
        fill(0,0,canvas.GetLogicalWidth(),canvas.GetLogicalHeight(),{.014f,.025f,.027f,.64f});
        fill(left,top,width,height,{.031f,.082f,.074f,.99f});
        fill(left,top,width,3,{.52f,.72f,.50f,1.f});
        unsigned row=0;
        const auto text=[&](const std::string& value,float y,int size){
            hud[row++].draw(value,left+margin,y,size,canvas,hdr,hdrScaling,cmd);
        };
        text("栖心 · 旅途一签",top+19,21);
        float y=top+63;
        for(const auto& line:quoteLines){text(line,y,serif);y+=serif+6;}
        text(current().source,y+3,body);
        y+=body+23;
        for(const auto& line:bodyLines){
            if(y>=top+height-60)break;
            text(line,y,body);y+=body+6;
        }
        if(!status.empty())text(status,top+height-52,13);
        text(hasDesktop()?"N 换一签    Enter 打开桌面版    J / Esc 返回":
            "N 换一签    J / Esc 返回",top+height-26,13);
    }

private:
    size_t index=0;
    std::vector<Quote> readings;
    std::filesystem::path launcher;
    HANDLE desktopProcess=nullptr;
    mutable std::array<HudText,14> hud;

    static std::vector<std::string> wrap(const std::string& utf8,unsigned count,unsigned limit)
    {
        std::wstring text;
        wi::helper::StringConvert(utf8,text);
        std::vector<std::string> lines;
        for(size_t start=0;start<text.size()&&lines.size()<limit;start+=count){
            auto part=text.substr(start,count);
            if(lines.size()+1==limit&&start+count<text.size())part.back()=L'…';
            std::string converted;
            wi::helper::StringConvert(part,converted);
            lines.push_back(std::move(converted));
        }
        return lines;
    }
};
}
