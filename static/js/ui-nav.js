// UI Lab 5 in the app (1.35.0): navigation and controls that are shared by every page.
//  - the dock: the phone menu becomes a glass dock with a round search; scrolling down shrinks it to a capsule of the
//    current section, scrolling up opens it again (N1);
//  - toolbar(scope, items): a floating set of the page's main actions above the dock instead of the old «+» (N5);
//  - tabs that follow the finger: a horizontal swipe over [data-swipe-pane] drags the tab and its highlight to the next
//    tab of [data-swipe-tabs] and opens it (N4);
//  - detents(sheet, close): a sheet with three heights — peek, half, full — that follows the finger; a tap on the grab
//    zone switches half ⇄ full, a pull below the peek closes it (N6);
//  - [data-scrub] switches can be led with a finger: the highlight rides under it and the item under the finger opens
//    when it is let go (C4);
//  - slideConfirm / holdConfirm: buying with a deliberate gesture on touch screens; Enter still works (C2);
//  - [data-until] counts down to a market's end every second; a market card's price flashes when it really changes (K6).
// Every gesture has a plain tap or key alternative; with «reduce motion» nothing slides.
// 1.41 (wave 4, П21): the mechanisms live in static/js/nav/*.js; this file starts them and re-exports them.
import { glide } from "./ui-motion.js";
import { dock, scrubber, shrinkOnScroll, swipeTabs, tbEsc, toolbar } from "./nav/bars.js";
export { dock, scrubber, shrinkOnScroll, swipeTabs, tbEsc, toolbar } from "./nav/bars.js";
import { detents, holdTo, longPress, pullToRefresh, swipeRows } from "./nav/gestures.js";
export { detents, holdTo, longPress, pullToRefresh, swipeRows } from "./nav/gestures.js";
import { holdConfirm, holdUpConfirm, privacy, privacyOn, setPrivacy, slideConfirm, ticker, unslide, untilText } from "./nav/money.js";
export { holdConfirm, holdUpConfirm, privacy, privacyOn, setPrivacy, slideConfirm, ticker, unslide, untilText } from "./nav/money.js";
import { clampMore, morphFrom, morphSwap, railDots, traderHover, flipCards } from "./nav/reveal.js";
export { clampMore, morphFrom, morphSwap, railDots, traderHover, flipCards } from "./nav/reveal.js";
import { coarse, haptic, hapticsOn, phone, reduce, setHaptics } from "./nav/shared.js";
export { coarse, haptic, hapticsOn, phone, reduce, setHaptics } from "./nav/shared.js";

export function startNav() {
  document.addEventListener("nebula:haptic", (e) => haptic(e.detail || [15]));
  longPress();
  pullToRefresh();
  shrinkOnScroll();
  privacy();
  traderHover();
  dock();
  swipeTabs();
  scrubber();
  ticker();
  flipCards();   // 1.44
}
export { glide };
