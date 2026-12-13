package com.blacktube.app.ui.screens

/** Built-in YouTube-specific ad rules (network, cosmetic and in-page script). */
object YouTubeAdRules {
    val hosts = listOf(
        "googleads.g.doubleclick.net", "static.doubleclick.net", "ad.doubleclick.net", "doubleclick.net",
        "pagead2.googlesyndication.com", "tpc.googlesyndication.com", "ade.googlesyndication.com", "googlesyndication.com",
        "googleadservices.com", "imasdk.googleapis.com", "2mdn.net", "adservice.google.", "moatads.com",
    )

    val paths = listOf(
        "/pagead/", "/api/stats/ads", "/api/stats/qoe?adformat", "/ptracking", "/pcs/activeview",
        "/get_midroll_info", "/get_midroll_", "/youtubei/v1/player/ad_break", "/youtubei/v1/log_event?alt=json&key=&ad",
        "&adformat=", "ad_flags=", "&ad_type=", "/generate_204?ad", "/csi_204?ad", "/api/stats/delayplay?ad",
        "/pagead/adview", "/pagead/interaction", "/api/stats/atr?",
    )

    val selectors = listOf(
        // desktop site (www.youtube.com)
        "ytd-ad-slot-renderer", "ytd-in-feed-ad-layout-renderer", "ytd-banner-promo-renderer", "ytd-statement-banner-renderer",
        "ytd-promoted-sparkles-web-renderer", "ytd-promoted-sparkles-text-search-renderer", "ytd-promoted-video-renderer",
        "ytd-display-ad-renderer", "ytd-compact-promoted-video-renderer", "ytd-action-companion-ad-renderer",
        "ytd-companion-slot-renderer", "ytd-player-legacy-desktop-watch-ads-renderer", "ytd-brand-video-singleton-renderer",
        "ytd-brand-video-shelf-renderer", "ytd-mealbar-promo-renderer", "ytd-ad-inline-playback-meta-block",
        "ytd-rich-item-renderer:has(ytd-ad-slot-renderer)", "ytd-rich-section-renderer:has(ytd-statement-banner-renderer)",
        "ytd-rich-section-renderer:has(ytd-ad-slot-renderer)",
        "ytd-engagement-panel-section-list-renderer[target-id=\"engagement-panel-ads\"]",
        "#masthead-ad", "#player-ads", "#panels > ytd-engagement-panel-section-list-renderer[target-id*=\"ads\"]",
        "ytd-enforcement-message-view-model", "ytu-ads-title-tray", "ytd-video-masthead-ad-advertiser-info-renderer",
        "ytd-search-pyv-renderer", "ytd-compact-promoted-item-renderer", "#promotion-shelf", "#shopping-timely-shelf",
        ".masthead-ad-control", ".ad-div", ".pyv-afc-ads-container", ".ytp-ad-progress", ".ytp-suggested-action-badge",
        "#shorts-inner-container > .ytd-shorts:has(> .ytd-reel-video-renderer > ytd-ad-slot-renderer)",
        ".ytd-watch-flexy > .ytd-watch-next-secondary-results-renderer > ytd-ad-slot-renderer",
        ".ytd-two-column-browse-results-renderer > ytd-rich-grid-renderer > #masthead-ad",
        "ytd-rich-item-renderer:has(> #content > ytd-ad-slot-renderer)", "tp-yt-paper-dialog:has(ytd-enforcement-message-view-model)",
        // mobile site (m.youtube.com)
        "ytm-promoted-sparkles-web-renderer", "ytm-promoted-video-renderer", "ytm-companion-ad-renderer",
        "ytm-ad-slot-renderer", "ytm-in-feed-ad-layout-renderer", "ytm-statement-banner-renderer",
        "ytm-brand-video-singleton-renderer", "ytm-brand-video-shelf-renderer", "ytm-mealbar-promo-renderer",
        "ytm-rich-item-renderer:has(ad-slot-renderer)", "ytm-item-section-renderer:has(ad-slot-renderer)",
        "ytm-rich-item-renderer:has(ytm-ad-slot-renderer)", "ytm-item-section-renderer:has(ytm-ad-slot-renderer)",
        "ad-slot-renderer", "lazy-list > ad-slot-renderer", ".ad-container", ".adDisplay",
        // Shorts ads
        "ytd-reel-video-renderer:has(ytd-ad-slot-renderer)", "ytd-reel-video-renderer:has(ad-slot-renderer)",
        "ytd-reel-video-renderer:has(.ytwReelsAdBadge)", "ytd-reel-video-renderer[is-ad]",
        "ytm-reel-video-renderer:has(ad-slot-renderer)", "ytm-reel-video-renderer:has(ytm-ad-slot-renderer)",
        "ytm-shorts-lockup-view-model:has(ad-slot-renderer)", "ytm-reel-item-renderer:has(.reel-ad-badge)",
        "ytd-reel-shelf-renderer:has(ytd-ad-slot-renderer)", "ytd-reel-shelf-renderer:has(ad-slot-renderer)",
        "ytm-reel-shelf-renderer:has(ad-slot-renderer)",
        // player overlays
        ".video-ads", ".ytp-ad-module", ".ytp-ad-overlay-container", ".ytp-ad-image-overlay", ".ytp-ad-text-overlay",
        ".ytp-paid-content-overlay", ".ytp-ce-element-show.ytp-ad-overlay", ".ad-showing .ytp-ad-player-overlay",
        ".ytp-ad-player-overlay-layout", ".ytp-ad-action-interstitial", ".ytp-suggested-action-badge-expanded",
    )
}
