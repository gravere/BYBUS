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
    public static boolean isPlayerClass(String name) {
        return "com.ProjectMoon.LimbusCompany.LimbusCompanyActivity".equals(name)
                || "com.unity3d.player.UnityPlayerActivity".equals(name)
                || "com.unity3d.player.UnityPlayerGameActivity".equals(name)
                || "com.google.firebase.MessagingUnityPlayerActivity".equals(name)
                || "com.google.firebase.MessagingUnityPlayerGameActivity".equals(name);
    }
}
