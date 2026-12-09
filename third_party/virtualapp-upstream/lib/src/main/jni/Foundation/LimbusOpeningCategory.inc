// Identify the scroll from the live category controls, not a guessed hierarchy name.
struct OpeningCategoryView {
    void *scroll=nullptr;
    std::vector<void *> rows;
};
OpeningCategoryView opening_category_view(void *panel) {
    OpeningCategoryView result;
    if(!panel||!visible(panel))return result;
    auto rows=objects(api.klass("MainUI.EgoGiftCategorySetUIToggleButton"));Root hold_rows(rows);
    if(!hold_rows.valid()||length(rows)>48)return result;
    for(int i=0;i<length(rows);++i) {
        void *row=element(rows,i);
        if(row&&visible(row)&&owned_by(row,panel))result.rows.push_back(row);
    }
    if(result.rows.empty())return result;
    auto scrolls=objects(api.klass("UnityEngine.UI.ScrollRect"));Root hold_scrolls(scrolls);
    if(!hold_scrolls.valid()||length(scrolls)>128)return result;
    for(int i=0;i<length(scrolls);++i) {
        void *scroll=element(scrolls,i);bool vertical=false;
        if(!scroll||!visible(scroll)||!owned_by(scroll,panel)||
            !get_bool(scroll,"get_vertical",vertical)||!vertical)continue;
        void *content=get_ref(scroll,"get_content","UnityEngine.RectTransform");
        void *viewport=get_ref(scroll,"get_viewport","UnityEngine.RectTransform");
        if(!content||!viewport||!owned_by(content,viewport)||!owned_by(viewport,scroll))continue;
        bool owns_all=true;
        for(void *row:result.rows)if(!owned_by(row,content)){owns_all=false;break;}
        if(!owns_all)continue;
        if(result.scroll){result.scroll=nullptr;return result;}
        result.scroll=scroll;
    }
    return result;
}
