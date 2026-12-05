// SudoOS defaults for Firefox (users can still change these in about:config).
// Android 12+ stops an app's background processes once it has more than 32 of them
// ("phantom process killer"), which kills Linux programs at random. Firefox normally uses a
// separate process for every site, so keep it to a few processes.
pref("fission.autostart", false);
pref("dom.ipc.processCount", 2);
pref("dom.ipc.processCount.webIsolated", 1);
pref("dom.ipc.processPrelaunch.enabled", false);
pref("browser.tabs.remote.separatePrivilegedContentProcess", false);
pref("browser.tabs.remote.separatePrivilegedMozillaWebContentProcess", false);
pref("network.process.enabled", false);

// Lighter on phones (no GPU inside proot: everything is drawn and decoded by the CPU)
// YouTube sends AV1 when it can; VP9/H.264 take much less CPU to decode
pref("media.av1.enabled", false);
// Don't keep whole pages in memory for the Back button, and free tabs when memory runs low
pref("browser.sessionhistory.max_total_viewers", 0);
pref("browser.tabs.unloadOnLowMemory", true);
