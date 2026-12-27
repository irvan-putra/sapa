// Properties for the Sapa web page (site/index.html).
//
// The page counts the people a camera sees and the hands they raise, and
// promises that the manual numbers and the number picker keep working without a
// camera, that its counters are counts (whole, never negative), that a pick
// stays inside the pool it names, that a logged round's percentage is that
// round's own counts, and that nothing leaves this site: camera frames are never
// saved or sent anywhere.
//
// The site also serves NOTICE.txt and the ONNX Runtime licence, so a property
// about the counting page only applies while the counting page is open.
import { always, extract } from "@antithesishq/bombadil";

export * from "@antithesishq/bombadil/browser/defaults";

const page = extract((state) => {
  const path = state.window.location.pathname;
  const read = (id: string) =>
    state.document.getElementById(id)?.textContent?.trim() ?? "";
  return {
    onApp: path === "/" || path.endsWith("/index.html"),
    people: read("mp"),
    hands: read("mh"),
    peak: read("mk"),
    source: read("src"),
    pick: read("pk"),
    log: read("log"),
  };
});

// "Camera frames are never saved": the page writes nothing to the browser.
const browserStorageEntries = extract(
  (state) =>
    state.window.localStorage.length + state.window.sessionStorage.length,
);

// "Never saved or sent anywhere": every resource it loads is its own.
const foreignResources = extract(
  (state) =>
    state.window.performance
      .getEntriesByType("resource")
      .map((entry) => entry.name)
      .filter((url) => !url.startsWith(state.window.location.origin)).length,
);

const wholeNumber = (text: string) => /^\d+$/.test(text);

// "Manual numbers (fallback)": a count is a count in every mode — a whole
// number, and never below zero however often "-" is pressed at nothing.
export const counters_are_whole_and_never_negative = always(() => {
  const p = page.current;
  if (!p.onApp) return true;
  return (
    wholeNumber(p.people) && wholeNumber(p.hands) && wholeNumber(p.peak)
  );
});

// The page always says where its numbers come from, and the line names one of
// the three sources it has: the camera, one picked photo, or manual numbers.
export const the_source_line_names_a_known_source = always(() => {
  const p = page.current;
  if (!p.onApp) return true;
  return (
    p.source === "source: camera" ||
    p.source === "source: photo (one pass, picked file)" ||
    /^source: manual numbers \(people \d+, hands \d+\)$/.test(p.source)
  );
});

// "Random number 1..N (no camera)": a number it names is inside the pool it
// names — never 0, never N+1, and a pick names the person it picked.
export const a_pick_stays_inside_the_pool_it_names = always(() => {
  const p = page.current;
  if (!p.onApp) return true;
  const number = /^Number (\d+) of (\d+) /.exec(p.pick);
  if (number !== null) {
    const n = Number(number[1]);
    const pool = Number(number[2]);
    return pool >= 1 && n >= 1 && n <= pool;
  }
  const picked = /^Picked #(\d+) of (\d+) /.exec(p.pick);
  if (picked !== null) {
    const index = Number(picked[1]);
    const pool = Number(picked[2]);
    return pool >= 1 && index >= 1 && index <= pool;
  }
  return true;
});

// The round log is a numbered list — Q1, Q2, ... with no gap and no repeat —
// and "(no rounds yet)" means no round has been asked.
export const round_log_entries_are_numbered_in_order = always(() => {
  const p = page.current;
  if (!p.onApp || p.log === "(no rounds yet)") return true;
  const lines = p.log.split("\n").filter((line) => line.trim() !== "");
  return lines.every((line, i) => line.startsWith(`Q${i + 1} `));
});

// A round's percentage is its own counts, and a round with nobody in the room
// shows no percentage at all rather than dividing by zero.
export const a_round_percentage_matches_its_counts = always(() => {
  const p = page.current;
  if (!p.onApp || p.log === "(no rounds yet)") return true;
  return p.log
    .split("\n")
    .filter((line) => line.trim() !== "")
    .every((line) => {
      const m = /^Q\d+ .*: (\d+) hands \/ (\d+) people(?: \((\d+)%\))?$/.exec(
        line,
      );
      if (m === null) return false;
      const hands = Number(m[1]);
      const people = Number(m[2]);
      if (people === 0) return m[3] === undefined;
      return (
        m[3] !== undefined &&
        Number(m[3]) === Math.round((100 * hands) / people)
      );
    });
});

export const nothing_is_saved_in_this_browser = always(
  () => browserStorageEntries.current === 0,
);

export const the_page_loads_nothing_from_another_site = always(
  () => foreignResources.current === 0,
);
