(function applyPageFilters(pref, siteId, scrollLocked, playbackOnly) {
    const xSite = /(^|\.)(x\.com|twitter\.com)$/.test(location.hostname);
    const videoSite = xSite || /(^|\.)(facebook\.com|fb\.com)$/.test(location.hostname);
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
    if (pref.search) selectors.push('[data-testid*="AppTabBar_Explore_Link"]', 'a[href*="/explore"]',
        'a[href*="/search"]', 'form[role=search]');
    if (pref.trends) selectors.push('[data-testid="sidebarColumn"]', '[aria-label*="Timeline: Explore"]');
    if (hideVideos) selectors.push('video', 'a[href*="/reel/"]', 'a[href*="/reels/"]',
        'a[href*="/i/videos"]', 'a[href*="/videos/"]', 'a[href*="/watch"]',
        'article:has(video)', 'article:has([data-video-id])',
        '[role=article]:has(video)', '[role=article]:has([data-video-id])');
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
        let lastY = window.scrollY;
        window.__focusSetScrollLocked = enabled => {
            if (enabled === locked) return;
            locked = enabled;
            lastY = window.scrollY;
            root.toggleAttribute('data-focus-scroll-locked', enabled);
        };
        window.addEventListener('scroll', () => {
            const y = window.scrollY;
            const delta = y - lastY;
            lastY = y;
            if (!locked && delta > 0 && bridge) {
                const allowed = bridge.onScroll(siteId, delta, window.innerHeight);
                if (allowed < 0) return;
                window.__focusSetScrollLocked(true);
                if (allowed < delta) window.scrollBy({top: allowed - delta, behavior: 'instant'});
                bridge.onScrollLimitAttempt();
            }
        }, {passive: true});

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
            if (/^\/(reel|reels|watch|videos)(\/|$)/i.test(location.pathname)) return true;
            for (const video of document.querySelectorAll('video')) {
                const rect = video.getBoundingClientRect();
                if (rect.width >= innerWidth * .75 && rect.height >= innerHeight * .65
                        && rect.bottom > 0 && rect.top < innerHeight) return true;
            }
            return false;
        }

        function isInsideScroller(target) {
            for (let node = target; node && node !== root; node = node.parentElement) {
                if (node !== document.scrollingElement && node.scrollHeight > node.clientHeight
                        && /^(auto|scroll|overlay)$/.test(getComputedStyle(node).overflowY)) return true;
            }
            return false;
        }

        function scrollUp(distance) {
            if (window.scrollY > 0) window.scrollBy({top: -distance, behavior: 'instant'});
        }

        let touchStart;
        let lastTouchY;
        let vertical;
        let blockedVideo;
        let nestedScroller;
        let notified;
        document.addEventListener('touchstart', event => {
            touchStart = event.touches.length === 1 ? event.touches[0] : null;
            if (!touchStart) return;
            lastTouchY = touchStart.clientY;
            vertical = undefined;
            blockedVideo = false;
            nestedScroller = undefined;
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
            if (nestedScroller === undefined) nestedScroller = isInsideScroller(event.target);
            if (nestedScroller) return;
            event.preventDefault();
            // The locked viewport can only move upward, even if a drag changes direction.
            if (distance > 0) scrollUp(distance);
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
                scrollUp(-event.deltaY * step);
            } else if (bridge) {
                bridge.onScrollLimitAttempt();
            }
        }, {capture: true, passive: false});
        document.addEventListener('keydown', event => {
            if (!locked || event.defaultPrevented || event.ctrlKey || event.metaKey || event.altKey) return;
            const target = event.target;
            if (target?.isContentEditable || target?.closest?.('input, textarea, select, [role="textbox"]')
                    || isInsideScroller(target)) return;
            let distance;
            if (event.key === 'ArrowUp') distance = 40;
            else if (event.key === 'PageUp') distance = innerHeight;
            else if (event.key === 'Home') distance = window.scrollY;
            else return;
            event.preventDefault();
            scrollUp(distance);
        });
    }
})
