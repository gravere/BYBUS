package com.lody.virtual.client.automation;

/** Main-thread observations scoped to one Activity, display epoch and game popup.
 * Accessed under the guest observer lock. No text or Android object is retained. */
public final class LimbusTeamEditorSample {
    private long activity, epoch, ticket, requestedAt, reportedAt;
    private int instance;
    private boolean pending, visible;

    public void clear() {
        instance=0;
        pending=visible=false;
        requestedAt=reportedAt=0;
    }

    public long request(long activity,long epoch,int popup,long now) {
        if(popup==0){ clear();return 0; }
        if(instance!=popup||this.activity!=activity||this.epoch!=epoch) {
            clear();
            instance=popup;
            this.activity=activity;
            this.epoch=epoch;
        } else if(now-requestedAt<(pending?600:120))return 0;
        pending=true;
        requestedAt=now;
        return ++ticket;
    }

    public void report(long id,long now,boolean open) {
        if(!pending||ticket!=id||instance==0)return;
        pending=false;
        visible=open;
        reportedAt=now;
    }

    public boolean open(long now) {
        return visible&&now>=reportedAt&&now-reportedAt<=600;
    }
}
