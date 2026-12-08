(function applyPageFilters(pref, siteId, scrollLocked, playbackOnly) {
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

    window.__focusVideoScrollEnabled = pref.blockVideoScroll;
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
            + 'overflow:visible;text-align:center;color:#8e8e8e;font:14px sans-serif}' : '')
        + 'html[data-focus-scroll-locked]{overflow-y:hidden!important;overscroll-behavior-y:none!important}';
    if (style.textContent !== rules) style.textContent = rules;

    if (!window.__focusInstalled) {
        if (instagramSite) installInstagramAppPromptFilter();
        installScrollTracking();
        window.__focusInstalled = true;
    }
    window.__focusSetScrollLocked(scrollLocked);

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

    function installScrollTracking() {
        const bridge = window.FocusBridge;
        const root = document.documentElement;
        let locked = false;
        // Test snapshots include these counters to show how the page handled touches.
        const touchStats = window.__focusTouchStats = {
            touchMoves: 0, cancelableMoves: 0, videoFeedGestures: 0, blockedMoves: 0, stoppedPageEvents: 0
        };
        const viewportScroller = () => document.scrollingElement || root;
        const lastScrollTops = new WeakMap([[viewportScroller(), window.scrollY]]);
        window.__focusSetScrollLocked = enabled => {
            if (enabled === locked) return;
            locked = enabled;
            root.toggleAttribute('data-focus-scroll-locked', enabled);
        };
        // LinkedIn and Instagram Reels scroll the feed in a full-height element instead of the window.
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
            // Feed videos on LinkedIn and Instagram fill most of the screen without being a full-screen video feed.
            if (linkedInSite) return false;
            if (instagramSite) return /^\/(reels?|[^/]+\/reel)(\/|$)/i.test(location.pathname);
            if (/^\/(reel|reels|watch|videos)(\/|$)/i.test(location.pathname)) return true;
            for (const video of document.querySelectorAll('video')) {
                const rect = video.getBoundingClientRect();
                if (rect.width >= innerWidth * .75 && rect.height >= innerHeight * .65
                        && rect.bottom > 0 && rect.top < innerHeight) return true;
            }
            return false;
        }

        // Instagram Reels use touch-action: none and swipe from their own pointer and touch handlers,
        // so cancelling the browser's scrolling is not enough: the swipe must not reach those handlers.
        function installInstagramReelsSwipeBlock() {
            let swipe;
            let blocking = false;
            const stop = event => {
                event.stopImmediatePropagation();
                touchStats.stoppedPageEvents++;
            };
            window.addEventListener('pointerdown', event => {
                if (!event.isTrusted || event.pointerType !== 'touch') return;
                swipe = {id: event.pointerId, x: event.clientX, y: event.clientY, target: event.target};
                blocking = false;
            }, true);
            window.addEventListener('pointermove', event => {
                if (!swipe || event.pointerId !== swipe.id) return;
                if (!blocking) {
                    const dx = Math.abs(event.clientX - swipe.x);
                    const dy = Math.abs(event.clientY - swipe.y);
                    if (Math.max(dx, dy) < 6 || dy <= dx || !isVideoFeed(swipe.target)) return;
                    blocking = true;
                }
                stop(event);
            }, true);
            for (const type of ['pointerup', 'pointercancel']) {
                window.addEventListener(type, event => {
                    if (!blocking || !event.isTrusted || event.pointerId !== swipe?.id) return;
                    stop(event);
                    swipe.target.dispatchEvent(new PointerEvent('pointercancel', {
                        bubbles: true, pointerId: event.pointerId, pointerType: 'touch', isPrimary: event.isPrimary
                    }));
                    swipe = null;
                }, true);
            }
            window.addEventListener('touchmove', event => {
                if (blocking) stop(event);
            }, true);
            for (const type of ['touchend', 'touchcancel']) {
                window.addEventListener(type, event => {
                    if (!blocking || !event.isTrusted) return;
                    blocking = false;
                    stop(event);
                    event.target.dispatchEvent(new TouchEvent('touchcancel', {
                        bubbles: true, changedTouches: [...event.changedTouches]
                    }));
                }, true);
            }
        }

        function isVerticalScroller(node) {
            return node instanceof Element && node !== viewportScroller()
                    && node.scrollHeight > node.clientHeight
                    && /^(auto|scroll|overlay)$/.test(getComputedStyle(node).overflowY);
        }

        function isPageScroller(node) {
            return (linkedInSite || instagramSite) && node.clientHeight >= innerHeight * .6 && isVerticalScroller(node);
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
        // Window capture listeners run before any touch handler the site adds.
        window.addEventListener('touchstart', event => {
            touchStart = event.touches.length === 1 ? event.touches[0] : null;
            if (!touchStart) return;
            lastTouchY = touchStart.clientY;
            vertical = undefined;
            blockedVideo = false;
            nestedScroller = undefined;
            pageScroller = undefined;
            notified = false;
        }, {capture: true, passive: true});
        window.addEventListener('touchmove', event => {
            if (!touchStart || event.touches.length !== 1) return;
            touchStats.touchMoves++;
            if (event.cancelable) touchStats.cancelableMoves++;
            const {clientX, clientY} = event.touches[0];
            const distance = clientY - lastTouchY;
            lastTouchY = clientY;
            if (vertical === undefined) {
                const dx = Math.abs(clientX - touchStart.clientX);
                const dy = Math.abs(clientY - touchStart.clientY);
                if (Math.max(dx, dy) < 6) return;
                vertical = dy > dx;
                if (vertical) blockedVideo = isVideoFeed(event.target);
                if (blockedVideo) touchStats.videoFeedGestures++;
            }
            if (!vertical || !event.cancelable) return;
            if (blockedVideo) {
                touchStats.blockedMoves++;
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
        // Registered last so the handlers above still see the swipe.
        if (instagramSite) installInstagramReelsSwipeBlock();
    }
})
