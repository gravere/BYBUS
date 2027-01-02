package com.lody.virtual.client.automation;

/** Unity Activity entry points; callers must also validate the virtual game package. */
public final class LimbusAutomationActivity {
    private LimbusAutomationActivity() { }
    /** A background observer can stay alive after pause; that is not a resumed window. */
    public static final class ResumeState<T> {
        private java.lang.ref.WeakReference<T> current = new java.lang.ref.WeakReference<>(null);
        public boolean enter(T activity, boolean observerRunning) {
            if (activity == current.get() && observerRunning) return false;
            current = new java.lang.ref.WeakReference<>(activity);
            return true;
        }
        public void leave(T activity) { if (current.get() == activity) clear(); }
        public void clear() { current.clear(); }
    }
    /** Identity UI is in a different process. Android may resume Unity before
     * it has a usable window. Only a pause consumes the short launch request. */
    static final class IdentityReturn<T> {
        private java.lang.ref.WeakReference<T> owner=new java.lang.ref.WeakReference<>(null);
        private long expires;
        private boolean away, returning;
        void requested(T player,long now) {
            if (player==null) return;
            if (!owns(player)) {
                owner=new java.lang.ref.WeakReference<>(player);
                away=false;
            }
            expires=now+5000;
            returning=false;
        }
        private boolean owns(T player) { return player!=null && owner.get()==player; }
        boolean blocks(T player,long now) { return owns(player) && (away || now<expires); }
        boolean pause(T player,long now) {
            if (!blocks(player,now)) return false;
            away=true;
            returning=false;
            return true;
        }
        boolean held(T player) { return owns(player) && away && !returning; }
        boolean resume(T player) {
            if (!owns(player) || !away) return false;
            returning=true;
            return true;
        }
        boolean ready(T player,boolean focused,boolean attached) {
            return owns(player) && returning && focused && attached;
        }
        void clear(T player) {
            if (!owns(player)) return;
            owner.clear();
            expires=0;
            away=returning=false;
        }
    }

    public static boolean isPlayerClass(String name) {
        return "com.ProjectMoon.LimbusCompany.LimbusCompanyActivity".equals(name)
                || "com.unity3d.player.UnityPlayerActivity".equals(name)
                || "com.unity3d.player.UnityPlayerGameActivity".equals(name)
                || "com.google.firebase.MessagingUnityPlayerActivity".equals(name)
                || "com.google.firebase.MessagingUnityPlayerGameActivity".equals(name);
    }
}
