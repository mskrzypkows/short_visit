(function applyPageFilters(pref, playbackOnly) {
    const xSite = /(^|\.)(x\.com|twitter\.com)$/.test(location.hostname);
    const linkedInSite = /(^|\.)linkedin\.com$/.test(location.hostname);
    const facebookSite = /(^|\.)(facebook\.com|fb\.com)$/.test(location.hostname);
    const instagramSite = /(^|\.)instagram\.com$/.test(location.hostname);
    const videoSite = xSite || linkedInSite || facebookSite || instagramSite;
    const hideVideos = videoSite && pref.videos;
    const wasHidingVideos = window.__focusHideVideos === true;
    window.__focusHideVideos = hideVideos;
    if (hideVideos && !window.__focusVideoPlaybackGuardInstalled) {
        window.__focusVideoPlaybackGuardInstalled = true;
        document.addEventListener('play', event => {
            if (window.__focusHideVideos && event.target instanceof HTMLVideoElement
                    && !event.target.paused) event.target.pause();
        }, true);
    }
    if (hideVideos && !wasHidingVideos) {
        for (const video of document.querySelectorAll('video')) {
            if (!video.paused || video.autoplay) video.pause();
        }
    }
    if (playbackOnly) return;

    const selectors = [];
    if (instagramSite) selectors.push('[data-focus-app-prompt]');
    // LinkedIn and Instagram link hashtags in posts to search pages, so only their search entry points are hidden.
    if (pref.search && linkedInSite) selectors.push('[role=search]', '[data-testid="typeahead-input"]');
    else if (pref.search && instagramSite) selectors.push('a[href="/explore/"]', 'a[href^="/explore/search"]');
    else if (pref.search) selectors.push('[data-testid*="AppTabBar_Explore_Link"]', 'a[href*="/explore"]',
        'a[href*="/search"]', 'form[role=search]');
    if (pref.search && facebookSite) selectors.push('[role=search]', 'input[type=search]',
        '[aria-label="Search" i]', '[aria-label^="Search Facebook" i]');
    if (pref.trends && xSite) selectors.push('[data-testid="sidebarColumn"]', '[aria-label*="Timeline: Explore"]');
    // Instagram's feed reserves space for posts by their expected height, so collapsing a post shifts the
    // rest out of view and leaves a blank screen. There, hidden videos keep their space instead.
    const blankedSelectors = [];
    const instagramVideoPosts = ['article:has(a[href*="/reel/"])', 'article:has(video):not(:has(li))'];
    if (hideVideos && instagramSite) {
        // Carousels keep their photos and only the video slide is hidden.
        blankedSelectors.push('video', 'a[href*="/reel/"]', 'a[href*="/reels/"]', ...instagramVideoPosts,
            ...instagramVideoPosts.map(post => post + ' *'));
    } else if (hideVideos) {
        selectors.push('video', 'a[href*="/reel/"]', 'a[href*="/reels/"]',
            'a[href*="/i/videos"]', 'a[href*="/videos/"]', 'a[href*="/watch"]',
            'article:has(video)', 'article:has([data-video-id])',
            '[role=article]:has(video)', '[role=article]:has([data-video-id])');
    }
    if (hideVideos && linkedInSite) selectors.push(
        '[data-testid="mainFeed"] [role=listitem]:has(video, [data-testid="poster-background"])');
    window.__focusHiddenSelectors = [...selectors, ...blankedSelectors];
    let style = document.getElementById('focus-style');
    if (!style) {
        style = document.createElement('style');
        style.id = 'focus-style';
        (document.head || document.documentElement).appendChild(style);
    }
    const rules = (selectors.length ? selectors.join(',') + '{display:none!important}' : '')
        + (blankedSelectors.length ? blankedSelectors.join(',') + '{visibility:hidden!important}' : '')
        + (hideVideos && instagramSite ? instagramVideoPosts.map(post => post + '::before').join(',')
            + '{content:"Video hidden";visibility:visible;display:block;position:relative;top:180px;height:0;'
            + 'overflow:visible;text-align:center;color:#8e8e8e;font:14px sans-serif}' : '');
    if (style.textContent !== rules) style.textContent = rules;

    if (!window.__focusFiltersInstalled) {
        if (instagramSite) installInstagramAppPromptFilter();
        window.__focusFiltersInstalled = true;
    }

    function installInstagramAppPromptFilter() {
        const controls = 'button, a, [role="button"], [role="link"]';
        const posts = 'article, [role="article"]';
        const marker = 'data-focus-app-prompt';
        const landmarks = 'article, main, nav, header, form, [role="article"], [role="navigation"], [role="dialog"]';
        const promptLabel = /^(?:use the app|open in (?:the )?app|użyj aplikacji)$/i;
        const normalize = text => (text || '').trim().replace(/\s+/g, ' ');

        function inspect(control) {
            if (control.closest(posts)) return;
            if (![control.textContent, control.getAttribute('aria-label')].some(
                    label => promptLabel.test(normalize(label)))) return;

            // Hide the whole floating prompt when its only other control is the dismiss icon.
            let target = control;
            for (let node = control.parentElement; node && node !== document.body; node = node.parentElement) {
                if (node.matches(landmarks)) break;
                if (!['fixed', 'sticky'].includes(getComputedStyle(node).position)) continue;
                const others = [...node.querySelectorAll(controls)].filter(other => other !== control);
                if (!node.querySelector(landmarks) && others.length <= 1 && others.every(other =>
                    other.matches('button, [role="button"]')
                    && /^(?:close|dismiss|zamknij)?$/i.test(normalize(other.getAttribute('aria-label') || other.textContent)))) {
                    target = node;
                }
                break;
            }
            target.setAttribute(marker, '');
        }

        function scan(root) {
            root.removeAttribute(marker);
            root.querySelectorAll('[' + marker + ']').forEach(node => node.removeAttribute(marker));
            if (root.closest(posts)) return;
            if (root.matches(controls)) inspect(root);
            root.querySelectorAll(controls).forEach(inspect);
        }

        scan(document.documentElement);
        new MutationObserver(records => {
            const roots = new Set();
            for (const record of records) {
                const element = record.target.nodeType === Node.TEXT_NODE ? record.target.parentElement : record.target;
                if (!element?.isConnected) continue;
                const enclosing = element.closest('[' + marker + ']') || element.closest(controls);
                if (enclosing) roots.add(enclosing);
                else for (const node of record.addedNodes) {
                    if (node.nodeType === Node.ELEMENT_NODE && node.isConnected) roots.add(node);
                }
            }
            roots.forEach(scan);
        }).observe(document.documentElement, {subtree: true, childList: true, characterData: true,
            attributes: true, attributeFilter: ['aria-label', 'role']});
    }
})
