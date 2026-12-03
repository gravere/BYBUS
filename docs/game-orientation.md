# Game orientation

The host stores the selected game direction atomically in `files/game-orientation`.
The guest reads it once per process; changing the option takes effect after restarting
the game. The default passes through the game's own orientation requests.

Only the game package's `com.ProjectMoon.LimbusCompany.LimbusCompanyActivity` and its
older `com.unity3d.player.UnityPlayerActivity` entry opt in. Matching only the Unity
base class misses the actual game launcher activity.
Register its real Activity token before `UnityPlayerActivity.onCreate`, then apply the
selection both at creation and when returning to the foreground. Later Unity requests
must obey the same preference: applying a direction only in lifecycle callbacks lets
Unity replace it after the render thread starts.

The common token-scoped policy covers `IActivityManager` on Android 8–9,
`IActivityTaskManager` on Android 10–11, and `IActivityClientController` from Android 12.
The existing ActivityClient proxy retains the original delegate and exception contract.
Recheck the controller when the game resumes, because launching a child Activity can
replace the framework's known controller instance.
Only the exact `setRequestedOrientation(IBinder, int)` request is changed. Other tokens,
including login and billing activities within the game process, pass through unchanged.
Destroyed activities lose their policy; weak token keys provide additional cleanup.
There is no rotation polling, timer, sensor override or system-setting write.

Regression coverage must include late contradictory Unity requests, both fixed landscape
directions, sensor landscape, default/invalid preferences, another Activity in the same
process, token removal and unknown method signatures. On a device, inspect the actual
WindowManager orientation after Unity has initialized and after background/foreground
transitions. A selected radio button or a successful build does not establish that the
game retained the requested direction.
