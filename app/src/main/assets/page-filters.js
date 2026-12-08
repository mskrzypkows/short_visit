(function applyPageFilters(pref, siteId, scrollLocked, playbackOnly) {
    const xSite = /(^|\.)(x\.com|twitter\.com)$/.test(location.hostname);
    const linkedInSite = /(^|\.)linkedin\.com$/.test(location.hostname);
    const facebookSite = /(^|\.)(facebook\.com|fb\.com)$/.test(location.hostname);
    const videoSite = xSite || linkedInSite || facebookSite;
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

    window.__focusVideoScrollEnabled = pref.blockVideoScroll;
    const selectors = [];
    // LinkedIn links hashtags and mentions in posts to /search, so only its search box is hidden.
    if (pref.search && linkedInSite) selectors.push('[role=search]', '[data-testid="typeahead-input"]');
    else if (pref.search) selectors.push('[data-testid*="AppTabBar_Explore_Link"]', 'a[href*="/explore"]',
        'a[href*="/search"]', 'form[role=search]');
    if (pref.search && facebookSite) selectors.push('[role=search]', 'input[type=search]',
        '[aria-label="Search" i]', '[aria-label^="Search Facebook" i]');
    if (pref.trends && xSite) selectors.push('[data-testid="sidebarColumn"]', '[aria-label*="Timeline: Explore"]');
    if (hideVideos) selectors.push('video', 'a[href*="/reel/"]', 'a[href*="/reels/"]',
        'a[href*="/i/videos"]', 'a[href*="/videos/"]', 'a[href*="/watch"]',
        'article:has(video)', 'article:has([data-video-id])',
        '[role=article]:has(video)', '[role=article]:has([data-video-id])');
    if (hideVideos && linkedInSite) selectors.push(
        '[data-testid="mainFeed"] [role=listitem]:has(video, [data-testid="poster-background"])');
    let style = document.getElementById('focus-style');
    if (!style) {
        style = document.createElement('style');
        style.id = 'focus-style';
        (document.head || document.documentElement).appendChild(style);
    }
    const rules = (selectors.length ? selectors.join(',') + '{display:none!important}' : '')
        + 'html[data-focus-scroll-locked]{overflow-y:hidden!important;overscroll-behavior-y:none!important}';
    if (style.textContent !== rules) style.textContent = rules;

    if (!window.__focusInstalled) {
        installScrollTracking();
        window.__focusInstalled = true;
    }
    window.__focusSetScrollLocked(scrollLocked);

    function installScrollTracking() {
        const bridge = window.FocusBridge;
        const root = document.documentElement;
        let locked = false;
        const viewportScroller = () => document.scrollingElement || root;
        const lastScrollTops = new WeakMap([[viewportScroller(), window.scrollY]]);
        window.__focusSetScrollLocked = enabled => {
            if (enabled === locked) return;
            locked = enabled;
            root.toggleAttribute('data-focus-scroll-locked', enabled);
        };
        // LinkedIn scrolls the feed in a full-height element instead of the window.
        document.addEventListener('scroll', event => {
            const scroller = event.target === document ? viewportScroller() : event.target;
            const isWindow = scroller === viewportScroller();
            if (!(scroller instanceof Element) || !isWindow && !isPageScroller(scroller)) return;
            const y = scroller.scrollTop;
            const lastY = lastScrollTops.get(scroller);
            lastScrollTops.set(scroller, y);
            if (lastY === undefined || y <= lastY || !bridge) return;
            if (locked) {
                // The CSS lock only covers the window, so undo inner scrolling such as flings.
                if (!isWindow) {
                    lastScrollTops.set(scroller, lastY);
                    scroller.scrollTop = lastY;
                }
                return;
            }
            const delta = y - lastY;
            const allowed = bridge.onScroll(siteId, delta, isWindow ? window.innerHeight : scroller.clientHeight);
            if (allowed < 0) return;
            window.__focusSetScrollLocked(true);
            if (allowed < delta) scroller.scrollBy({top: allowed - delta, behavior: 'instant'});
            bridge.onScrollLimitAttempt();
        }, {capture: true, passive: true});

        function isXVideoFeed(target) {
            if (/^\/i\/videos(\/|$)/i.test(location.pathname)) return true;
            if (!/^\/[^/]+\/status\/[^/]+\/[^/]+/.test(location.pathname)) return false;
            // X can open its video feed in a fixed overlay on a post URL.
            for (let node = target; node && node !== root; node = node.parentElement) {
                if (!(node instanceof Element)) continue;
                const style = getComputedStyle(node);
                if (style.position === 'fixed' && style.top === '0px' && style.bottom === '0px'
                        && node.querySelector('video:not(article video, [role="article"] video)')) return true;
            }
            return false;
        }

        function isVideoFeed(target) {
            if (!videoSite || !window.__focusVideoScrollEnabled) return false;
            const fullscreen = document.fullscreenElement;
            if (fullscreen?.matches('video') || fullscreen?.querySelector('video')) return true;
            if (xSite) return isXVideoFeed(target);
            // Portrait videos fill most of LinkedIn's feed without being a full-screen video feed.
            if (linkedInSite) return false;
            if (/^\/(reel|reels|watch|videos)(\/|$)/i.test(location.pathname)) return true;
            for (const video of document.querySelectorAll('video')) {
                const rect = video.getBoundingClientRect();
                if (rect.width >= innerWidth * .75 && rect.height >= innerHeight * .65
                        && rect.bottom > 0 && rect.top < innerHeight) return true;
            }
            return false;
        }

        function isVerticalScroller(node) {
            return node instanceof Element && node !== viewportScroller()
                    && node.scrollHeight > node.clientHeight
                    && /^(auto|scroll|overlay)$/.test(getComputedStyle(node).overflowY);
        }

        function isPageScroller(node) {
            return linkedInSite && node.clientHeight >= innerHeight * .6 && isVerticalScroller(node);
        }

        function isInsideScroller(target) {
            for (let node = target; node && node !== root; node = node.parentElement) {
                if (isVerticalScroller(node) && !isPageScroller(node)) return true;
            }
            return false;
        }

        function pageScrollerOf(target) {
            for (let node = target; node && node !== root; node = node.parentElement) {
                if (isPageScroller(node)) return node;
            }
            return viewportScroller();
        }

        function scrollUp(scroller, distance) {
            if (scroller.scrollTop > 0) scroller.scrollBy({top: -distance, behavior: 'instant'});
        }

        let touchStart;
        let lastTouchY;
        let vertical;
        let blockedVideo;
        let nestedScroller;
        let pageScroller;
        let notified;
        document.addEventListener('touchstart', event => {
            touchStart = event.touches.length === 1 ? event.touches[0] : null;
            if (!touchStart) return;
            lastTouchY = touchStart.clientY;
            vertical = undefined;
            blockedVideo = false;
            nestedScroller = undefined;
            pageScroller = undefined;
            notified = false;
        }, {capture: true, passive: true});
        document.addEventListener('touchmove', event => {
            if (!touchStart || event.touches.length !== 1) return;
            const {clientX, clientY} = event.touches[0];
            const distance = clientY - lastTouchY;
            lastTouchY = clientY;
            if (vertical === undefined) {
                const dx = Math.abs(clientX - touchStart.clientX);
                const dy = Math.abs(clientY - touchStart.clientY);
                if (Math.max(dx, dy) < 6) return;
                vertical = dy > dx;
                if (vertical) blockedVideo = isVideoFeed(event.target);
            }
            if (!vertical || !event.cancelable) return;
            if (blockedVideo) {
                event.preventDefault();
                return;
            }
            if (!locked) return;
            if (nestedScroller === undefined) {
                nestedScroller = isInsideScroller(event.target);
                pageScroller = pageScrollerOf(event.target);
            }
            if (nestedScroller) return;
            event.preventDefault();
            // The locked viewport can only move upward, even if a drag changes direction.
            if (distance > 0) scrollUp(pageScroller, distance);
            if (distance < 0 && !notified && bridge) {
                notified = true;
                bridge.onScrollLimitAttempt();
            }
        }, {capture: true, passive: false});
        document.addEventListener('wheel', event => {
            if (!event.cancelable || event.ctrlKey || Math.abs(event.deltaY) <= Math.abs(event.deltaX)) return;
            if (isVideoFeed(event.target)) {
                event.preventDefault();
                return;
            }
            if (!locked || isInsideScroller(event.target)) return;
            event.preventDefault();
            if (event.deltaY < 0) {
                const step = event.deltaMode === 1 ? 16 : event.deltaMode === 2 ? innerHeight : 1;
                scrollUp(pageScrollerOf(event.target), -event.deltaY * step);
            } else if (bridge) {
                bridge.onScrollLimitAttempt();
            }
        }, {capture: true, passive: false});
        document.addEventListener('keydown', event => {
            if (!locked || event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey) return;
            const target = event.target;
            if (target?.isContentEditable || target?.closest?.('input, textarea, select, [role="textbox"]')
                    || isInsideScroller(target)) return;
            const scroller = pageScrollerOf(target);
            let distance;
            if (event.key === 'ArrowUp') distance = 40;
            else if (event.key === 'PageUp') distance = scroller === viewportScroller() ? innerHeight : scroller.clientHeight;
            else if (event.key === 'Home') distance = scroller.scrollTop;
            else return;
            event.preventDefault();
            scrollUp(scroller, distance);
        });
    }
})
