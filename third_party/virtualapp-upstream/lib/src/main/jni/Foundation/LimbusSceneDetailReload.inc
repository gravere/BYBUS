namespace scene_detail {
const char *mat_type="UnityEngine.Material";
const char *go_type="UnityEngine.GameObject";
const char *sprite_name="olga_ism_Gradiant";
struct Lease {
    Ref gradient,bubble,mask,stockSprite,stockGradientMat,stockBubbleMat,gradientMaterial,bubbleMaterial,sprite,texture;
    bool originalMask=true;
    bool maskTouched=false;
    bool committed=false;
    std::string key;
};
Lease lease;
std::string lastReport;
struct Methods {
    Method getSprite,setSprite,getMaterial,setMaterial,alive,self,setActive,getFloat,setFloat,destroy;
};
Methods methods() {
    return {find(image_type,"get_sprite","",sprite_type),find(image_type,"set_sprite",sprite_type,"System.Void"),
        find("UnityEngine.UI.Graphic","get_material","",mat_type),find("UnityEngine.UI.Graphic","set_material",mat_type,"System.Void"),
        find("UnityEngine.Object","op_Implicit","UnityEngine.Object","System.Boolean",true),
        find(go_type,"get_activeSelf","","System.Boolean"),find(go_type,"SetActive","System.Boolean","System.Void"),
        find(mat_type,"GetFloat","System.String","System.Single"),find(mat_type,"SetFloat","System.String,System.Single","System.Void"),
        find("UnityEngine.Object","Destroy","UnityEngine.Object","System.Void",true)};
}
void report(const char *status,const char *reason="") {
    auto trace=std::string(status)+":"+reason;
    if(lastReport!=trace) {
        __android_log_print(ANDROID_LOG_INFO,"BybusMods","detail portrait %s %s",status,reason);
        lastReport=trace;
    }
    if(std::string(status)=="detail-unsupported"&&*reason)ask("diag:detail "+std::string(reason).substr(0,156),"portrait-report");
    else ask(status,"portrait-report");
}
Ref hold(void *o){return limbus_managed::retain(api.gc,o);}
std::string name(void *object) {
    if(!object)return {};
    auto value=managed_json(api.call(get_name,object),96);
    return value.size()>=2 ? value.substr(1,value.size()-2):std::string{};
}
bool exists(const Methods &m,const Ref &object) {
    bool valid=false;
    if(!object||!object->get())return false;
    void *args[]={object->get()};
    return api.value(m.alive,nullptr,valid,args)&&valid;
}
bool assign(const Method &setter,const Method &getter,const Ref &obj,const Ref &value) {
    if(!obj||!value)return false;
    void *args[]={value->get()};
    return api.perform(setter,obj->get(),args)&&api.call(getter,obj->get())==value->get();
}
void dispose(const Methods &m,const Ref &r) {
    if(exists(m,r)){void *args[]={r->get()};api.perform(m.destroy,nullptr,args);}
}
bool restore(const Methods &m,Lease &old) {
    auto put=[&](const Method &s,const Method &g,const Ref &which,const Ref &mod,const Ref &stock) {
        if(!exists(m,which)||!mod||api.call(g,which->get())!=mod->get())return true;
        return assign(s,g,which,stock);
    };
    bool ok=put(m.setSprite,m.getSprite,old.gradient,old.sprite,old.stockSprite);
    ok=put(m.setMaterial,m.getMaterial,old.gradient,old.gradientMaterial,old.stockGradientMat)&&ok;
    ok=put(m.setMaterial,m.getMaterial,old.bubble,old.bubbleMaterial,old.stockBubbleMat)&&ok;
    if (old.maskTouched&&exists(m,old.mask)) {
        bool value=false;
        void *args[]={&old.originalMask};
        const bool read=api.value(m.self,old.mask->get(),value);
        if(!read||value!=old.originalMask) {
            ok=api.perform(m.setActive,old.mask->get(),args)&&
                api.value(m.self,old.mask->get(),value)&&value==old.originalMask&&ok;
        }
    }
    if(!ok)return false;
    dispose(m,old.sprite);dispose(m,old.texture);dispose(m,old.gradientMaterial);dispose(m,old.bubbleMaterial);
    old=Lease{};
    return true;
}
Ref parentNamed(void *c,const char *child,const char *parent) {
    auto t=hold(api.call(get_transform,c));
    auto p=t?hold(api.call(transform_parent,t->get())):Ref{};
    if(!t||!p||name(t->get())!=child||name(p->get())!=parent)return {};
    auto a=hold(api.call(transform_parent,p->get()));
    if(!a)return {};
    auto n=name(a->get());
    return n=="10807_gacksung(Clone)"||n=="10807_gacksung"?a:Ref{};
}
Ref enclosing(void *component,const char *owner) {
    Ref t=hold(api.call(get_transform,component));
    for(int depth=0;t&&depth<20;++depth) {
        if(name(t->get())==owner)return t;
        t=hold(api.call(transform_parent,t->get()));
    }
    return {};
}
Ref maskFor(const Ref &root,const Ref &gradient,std::string &reason) {
    const auto isMaskName=[](const std::string &n) {
        return n=="FXMASK"||n=="FXMASK(Clone)"||n=="FXMASK (Clone)";
    };
    auto count=find("UnityEngine.Transform","get_childCount","","System.Int32");
    auto child=find("UnityEngine.Transform","GetChild","System.Int32","UnityEngine.Transform");
    int32_t n=0;
    Ref found;
    reason=std::string("child=")+std::to_string(!!count)+"/"+std::to_string(!!child);
    if(count&&child&&api.value(count,root->get(),n)&&n>=1&&n<=64) {
        reason+=" N"+std::to_string(n);
        for(int32_t i=0;i<n;++i) {
            void *args[]={&i};
            auto t=hold(api.call(child,root->get(),args));
            auto tn=t?name(t->get()):std::string{};
            if(reason.size()<72)reason+=" "+tn;
            if(!t||!isMaskName(tn))continue;
            if(found){reason="multiple FXMASK";return {};}
            found=hold(api.call(get_game_object,t->get()));
        }
        if(found)return found;
    }
    auto klass=api.klass("UnityEngine.SpriteMask");
    if(!klass){reason+=" no SpriteMask class";return {};}
    auto sm=hold(api.type_object(api.class_type(klass)));
    if(get_children&&sm) {
        bool inactive=true;
        void *args[]={sm->get(),&inactive};
        auto listed=hold(api.call(get_children,root->get(),args));
        if(listed) {
            const auto m=length(listed->get());
            reason+=" sub="+std::to_string(m);
            for(int i=0;i<m;++i) {
                auto node=hold(element(listed->get(),i));
                if(!node||!isMaskName(name(node->get())))continue;
                if(found){reason="multiple subtree FXMASK";return {};}
                found=hold(api.call(get_game_object,node->get()));
            }
            if(found)return found;
        }
    }
    // Some Unity views reparent the mask. Only consider the exact SpriteMask
    // texture under the same live personality-illustration instance.
    auto scope=enclosing(gradient->get(),"[Script]LeftSidePersonalityIllust");
    auto sprite=find("UnityEngine.SpriteMask","get_sprite","","UnityEngine.Sprite");
    auto list=objects(klass,true);
    reason+=" all="+std::to_string(length(list));
    if(!scope||!sprite||!active)return {};
    struct MaskNode {Ref object,transform;};
    std::vector<MaskNode> qualified,visibleMasks;
    for(int i=0;i<length(list);++i) {
        auto node=hold(element(list,i));
        if(!node||!isMaskName(name(node->get())))continue;
        auto other=enclosing(node->get(),"[Script]LeftSidePersonalityIllust");
        if(!other||other->get()!=scope->get())continue;
        auto maskSprite=hold(api.call(sprite,node->get()));
        if(!maskSprite||name(maskSprite->get())!="FX_Tex_Mask_Squere_Sprite")continue;
        auto go=hold(api.call(get_game_object,node->get()));
        if(!go)continue;
        const auto duplicate=std::any_of(qualified.begin(),qualified.end(),[&](const MaskNode &v){return v.object->get()==go->get();});
        if(duplicate)continue;
        auto t=hold(api.call(get_transform,node->get()));
        if(!t){reason="missing FXMASK transform";return {};}
        qualified.push_back({go,t});
        bool liveMask=false;
        if(!api.value(active,go->get(),liveMask)){reason="unreadable playout state";return {};}
        if(liveMask)visibleMasks.push_back({go,t});
        if(reason.size()<90) {
            auto p=hold(api.call(transform_parent,t->get()));
            reason+=" "+name(p?p->get():nullptr)+(liveMask?":on":":off");
        }
    }
    if(qualified.size()==1)return qualified.front().object;
    if(visibleMasks.size()==1)return visibleMasks.front().object;
    // The Android detail controller can move the mask into a sibling branch
    // and nest an extra SpriteMask beneath it. Only the common qualified mask
    // ancestor is changed, so Unity also hides its children and restores them
    // with their original activeSelf flags.
    for(const auto &outer:visibleMasks) {
        auto parent=hold(api.call(transform_parent,outer.transform->get()));
        if(!parent||parent->get()!=scope->get())continue;
        const auto covers=[&](const MaskNode &node) {
            auto t=node.transform;
            for(int i=0;t&&i<12;++i) {
                if(t->get()==outer.transform->get())return true;
                if(t->get()==scope->get())return false;
                t=hold(api.call(transform_parent,t->get()));
            }
            return false;
        };
        if(std::all_of(visibleMasks.begin(),visibleMasks.end(),covers))return outer.object;
    }
    reason+=" count="+std::to_string(visibleMasks.size())+"/"+std::to_string(qualified.size());
    return {};
}
void draw(const std::string &wanted) {
    if(wanted.empty()&&!lease.gradient)return;
    auto m=methods();
    if(!m.getSprite||!m.setSprite||!m.getMaterial||!m.setMaterial||!m.alive||!m.self||
        !m.setActive||!m.getFloat||!m.setFloat||!m.destroy||!get_transform||!transform_parent||!get_game_object) {
        report("detail-unsupported","methods");
        return;
    }
    if(lease.gradient) {
        bool maskActive=true;
        if(lease.committed&&wanted==lease.key&&exists(m,lease.gradient)&&exists(m,lease.bubble)&&
            exists(m,lease.mask)&&visible(lease.gradient->get())&&
            api.call(m.getSprite,lease.gradient->get())==lease.sprite->get()&&
            api.call(m.getMaterial,lease.gradient->get())==lease.gradientMaterial->get()&&
            api.call(m.getMaterial,lease.bubble->get())==lease.bubbleMaterial->get()&&
            api.value(m.self,lease.mask->get(),maskActive)&&!maskActive) {
            // A republished selection can keep the exact same live objects.
            // Acknowledge the new request only after this frame's readback.
            report("detail-applied");
            return;
        }
        if(!restore(m,lease))return;
        report("detail-restored");
    }
    if(wanted.empty())return;
    auto images=objects(api.klass(image_type));
    Lease plan;
    Ref root;
    auto inDetail=[](const std::string &h) {
        return h.find("[Script]UnitInformationController_Renewal")!=std::string::npos&&
            h.find("[Script]LeftSidePersonalityIllust")!=std::string::npos;
    };
    Ref bubbleRoot;
    for(int i=0;i<length(images);++i) {
        void *o=element(images,i);
        if(!o)continue;
        auto n=name(o);
        if(n!="Gradiant1"&&n!="BubbleGradiant1")continue;
        if(!visible(o)||!inDetail(path(o)))continue;
        Ref a=parentNamed(o,n.c_str(),"Pivot");
        if(!a)continue;
        if(n=="Gradiant1") {
            if(plan.gradient){report("detail-unsupported");return;}
            plan.gradient=hold(o);root=a;
        } else {
            if(plan.bubble){report("detail-unsupported");return;}
            plan.bubble=hold(o);bubbleRoot=a;
        }
    }
    if(!plan.gradient||!plan.bubble||!root||!bubbleRoot||root->get()!=bubbleRoot->get()) {
        report("detail-waiting","owner");return;
    }
    std::string maskReason;
    plan.mask=maskFor(root,plan.gradient,maskReason);
    plan.stockSprite=hold(api.call(m.getSprite,plan.gradient->get()));
    plan.stockGradientMat=hold(api.call(m.getMaterial,plan.gradient->get()));
    plan.stockBubbleMat=hold(api.call(m.getMaterial,plan.bubble->get()));
    auto property=hold(api.string_new("_Dissolve"));
    float gradientValue=0,bubbleValue=0;
    void *prop[]={property?property->get():nullptr};
    auto spriteName=name(plan.stockSprite?plan.stockSprite->get():nullptr);
    auto gradientName=name(plan.stockGradientMat?plan.stockGradientMat->get():nullptr);
    auto bubbleName=name(plan.stockBubbleMat?plan.stockBubbleMat->get():nullptr);
    auto hasFloat=find(mat_type,"HasProperty","System.String","System.Boolean");
    bool hasGradient=false,hasBubble=false;
    const bool maskRead=plan.mask&&api.value(m.self,plan.mask->get(),plan.originalMask);
    const bool gradientRead=property&&plan.stockGradientMat&&
        (!hasFloat||(api.value(hasFloat,plan.stockGradientMat->get(),hasGradient,prop)&&hasGradient))&&
        api.value(m.getFloat,plan.stockGradientMat->get(),gradientValue,prop);
    const bool bubbleRead=property&&plan.stockBubbleMat&&
        (!hasFloat||(api.value(hasFloat,plan.stockBubbleMat->get(),hasBubble,prop)&&hasBubble))&&
        api.value(m.getFloat,plan.stockBubbleMat->get(),bubbleValue,prop);
    auto knownMaterial=[](const std::string &v) {
        return v=="olga_ism_BubbleGradiant1"||v=="olga_ism_BubbleGradiant1 (Instance)"||
               v=="olga_ism_BubbleGradiant1(Clone)"||v=="olga_ism_BubbleGradiant1 (Clone)";
    };
    if(!maskRead||!gradientRead||!bubbleRead||spriteName!=sprite_name||
       !knownMaterial(gradientName)||!knownMaterial(bubbleName)||
       !std::isfinite(gradientValue)||!std::isfinite(bubbleValue)||
       std::fabs(gradientValue)>50||std::fabs(bubbleValue)>50) {
        const auto reason=(!maskRead?"mask "+maskReason+"; ":"")+"stock "+spriteName+
            " gradient="+gradientName+":"+std::to_string(gradientRead)+":"+std::to_string(gradientValue)+
            " bubble="+bubbleName+":"+std::to_string(bubbleRead)+":"+std::to_string(bubbleValue);
        report("detail-unsupported",reason.c_str());return;
    }
    auto getrect=find(sprite_type,"get_rect","","UnityEngine.Rect");
    auto getpivot=find(sprite_type,"get_pivot","","UnityEngine.Vector2");
    auto getppu=find(sprite_type,"get_pixelsPerUnit","","System.Single");
    auto ctor=find(texture_type,".ctor","System.Int32,System.Int32,UnityEngine.TextureFormat,System.Boolean","System.Void");
    auto ctorLinear=find(texture_type,".ctor","System.Int32,System.Int32,UnityEngine.TextureFormat,System.Boolean,System.Boolean","System.Void");
    auto upload=find(texture_type,"LoadRawTextureData","System.Byte[]","System.Void");
    auto uploadImpl=find(texture_type,"LoadRawTextureDataImplArray","System.Byte[]","System.Boolean");
    auto apply=find(texture_type,"Apply","System.Boolean,System.Boolean","System.Void");
    if(!apply)apply=find(texture_type,"ApplyImpl","System.Boolean,System.Boolean","System.Void");
    auto read=find("System.IO.File","ReadAllBytes","System.String","System.Byte[]",true);
    auto create=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single,System.UInt32,UnityEngine.SpriteMeshType,UnityEngine.Vector4,System.Boolean,UnityEngine.SecondarySpriteTexture[]",sprite_type,true);
    auto simple=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single",sprite_type,true);
    auto extended=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2,System.Single,System.UInt32,UnityEngine.SpriteMeshType,UnityEngine.Vector4,System.Boolean",sprite_type,true);
    auto shorter=find(sprite_type,"Create","UnityEngine.Texture2D,UnityEngine.Rect,UnityEngine.Vector2",sprite_type,true);
    auto clone=find(mat_type,".ctor",mat_type,"System.Void");
    auto instantiate=find("UnityEngine.Object","Instantiate","UnityEngine.Object","UnityEngine.Object",true);
    auto wrap=find("UnityEngine.Texture","set_wrapMode","UnityEngine.TextureWrapMode","System.Void");
    auto setName=find("UnityEngine.Object","set_name","System.String","System.Void");
    Rect rect{};V2 pivot{};float ppu=0;
    if(!getrect||!getpivot||!getppu||(!ctor&&!ctorLinear)||(!upload&&!uploadImpl)||!apply||!read||
        (!create&&!extended&&!simple&&!shorter)||(!clone&&!instantiate)||!api.value(getrect,plan.stockSprite->get(),rect)||!api.value(getpivot,plan.stockSprite->get(),pivot)||
        !api.value(getppu,plan.stockSprite->get(),ppu)||rect.x!=0||rect.y!=0||rect.w!=1920||rect.h!=1080||
        !(ppu>0&&ppu<10000)||!(pivot.x>=0&&pivot.x<=rect.w&&pivot.y>=0&&pivot.y<=rect.h)) {
        const auto detail="geometry "+std::to_string((int)rect.w)+"x"+std::to_string((int)rect.h)+
            " ctor="+std::to_string(!!(ctor||ctorLinear))+" raw="+std::to_string(!!(upload||uploadImpl))+
            " create="+std::to_string(!!(create||extended||simple||shorter))+
            " clone="+std::to_string(!!(clone||instantiate))+" wrap="+std::to_string(!!wrap);
        report("detail-unsupported",detail.c_str());return;
    }
    auto file=hold(api.string_new(wanted.c_str()));
    void *fileArgs[]={file?file->get():nullptr};
    auto bytes=file?hold(api.call(read,nullptr,fileArgs)):Ref{};
    int32_t len=0;
    if(!bytes||!api.value(array_length,bytes->get(),len)||len!=1920*1080*4) {report("detail-unsupported","raw file");return;}
    plan.texture=hold(api.object_new(api.klass(texture_type)));

    int32_t w=1920,h=1080,fmt=4,clamp=1;
    bool no=false,yes=true;
    void *size[]={&w,&h,&fmt,&no,&no};
    void *rgba[]={bytes->get()},*applyArgs[]={&no,&yes},*wrapArgs[]={&clamp};

    float modified=-2;
    void *setFloat[]={property->get(),&modified};
    bool uploaded=false;
    if(plan.texture&&api.perform(ctor?ctor:ctorLinear,plan.texture->get(),size)) {
        uploaded=upload?api.perform(upload,plan.texture->get(),rgba):
            api.value(uploadImpl,plan.texture->get(),uploaded,rgba)&&uploaded;
    }
    auto cloneFor=[&](const Ref &stock,Ref &copy) {
        void *args[]={stock->get()};
        if(clone) {
            copy=hold(api.object_new(api.klass(mat_type)));
            if(!copy||!api.perform(clone,copy->get(),args))copy.reset();
        }
        if(!copy&&instantiate)copy=hold(api.call(instantiate,nullptr,args));
        float readback=0;
        return copy&&copy->get()!=stock->get()&&api.object_class(copy->get())==api.klass(mat_type)&&
            api.perform(m.setFloat,copy->get(),setFloat)&&
            api.value(m.getFloat,copy->get(),readback,prop)&&readback==modified;
    };
    if(!uploaded||!api.perform(apply,plan.texture->get(),applyArgs)||(wrap&&!api.perform(wrap,plan.texture->get(),wrapArgs))||
       !cloneFor(plan.stockGradientMat,plan.gradientMaterial)||!cloneFor(plan.stockBubbleMat,plan.bubbleMaterial)) {
        restore(m,plan);report("detail-unsupported","prepare material or texture");return;
    }
    pivot.x/=rect.w;pivot.y/=rect.h;
    uint32_t extrude=0;int32_t mesh=0;float border[4]={};
    void *spriteArgs[]={plan.texture->get(),&rect,&pivot,&ppu,&extrude,&mesh,border,&no,nullptr};
    plan.sprite=hold(api.call(create?create:extended?extended:simple?simple:shorter,nullptr,spriteArgs));
    if(setName&&plan.sprite) {
        auto sn=hold(api.string_new(sprite_name));if(sn){void *args[]={sn->get()};api.perform(setName,plan.sprite->get(),args);}
    }
    if(!plan.sprite||ask("","detail-portrait")!=wanted) {
        restore(m,plan);report("detail-unsupported","create sprite or newer selection");return;
    }
    // Own every successful step before the next mutation; undo partial writes.
    plan.key=wanted;
    const bool set=assign(m.setMaterial,m.getMaterial,plan.gradient,plan.gradientMaterial)&&
        assign(m.setMaterial,m.getMaterial,plan.bubble,plan.bubbleMaterial)&&
        assign(m.setSprite,m.getSprite,plan.gradient,plan.sprite);
    bool maskOff=false;
    if(set) {
        bool maskValue=true;
        void *args[]={&no};
        plan.maskTouched=true;
        maskOff=api.perform(m.setActive,plan.mask->get(),args)&&
            api.value(m.self,plan.mask->get(),maskValue)&&!maskValue;
    }
    if(!set||!maskOff) {
        if(!restore(m,plan))lease=std::move(plan);
        report("detail-unsupported","transaction");return;
    }
    plan.committed=true;
    lease=std::move(plan);
    report("detail-applied");
}
}
