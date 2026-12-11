const blockedHosts = [
  "doubleclick.net",
  "googlesyndication.com",
  "googleadservices.com",
  "adservice.google.com",
  "2mdn.net",
  "googletagmanager.com",
  "google-analytics.com"
];

const blockedFragments = [
  "/pagead/",
  "/ptracking",
  "/api/stats/ads",
  "/get_midroll_info",
  "/youtubei/v1/log_event",
  "/pcs/activeview",
  "adformat=",
  "&ad_type="
];

browser.webRequest.onBeforeRequest.addListener(
  (details) => {
    const url = details.url.toLowerCase();
    for (const host of blockedHosts) {
      if (url.includes(host)) return { cancel: true };
    }
    for (const frag of blockedFragments) {
      if (url.includes(frag)) return { cancel: true };
    }
    return {};
  },
  { urls: ["<all_urls>"] },
  ["blocking"]
);

browser.runtime.onMessage.addListener((msg) => {
  if (msg && (msg.action === "download" || msg.action === "offline")) {
    return browser.runtime.sendNativeMessage("youtubelite", msg);
  }
  return undefined;
});
