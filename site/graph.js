// Draws two time lanes for one payment job: a direct worker, and the same job behind zeebe-orch.
(() => {
  const TIMEOUT = 5;          // minutes Zeebe locks the job
  const SPAN = 25;            // minutes shown
  const HEIGHT = 152;
  const slider = document.getElementById("minutes");
  const output = document.getElementById("minutes-out");
  const lanes = document.getElementById("lanes");

  const svg = (name, attributes, text) => {
    const element = document.createElementNS("http://www.w3.org/2000/svg", name);
    Object.entries(attributes).forEach(([key, value]) => element.setAttribute(key, value));
    if (text !== undefined) element.textContent = text;
    return element;
  };

  // Until the first worker finishes, Zeebe offers the job to another one after every timeout.
  const directRuns = (minutes) => Array.from({ length: Math.ceil(minutes / TIMEOUT) }, (_, index) => index * TIMEOUT);
  // The orchestrator extends the lock whenever half of it is used up.
  const renewals = (minutes) => {
    const times = [];
    for (let at = TIMEOUT / 2; at < minutes; at += TIMEOUT / 2) times.push(at);
    return times;
  };

  function drawLane({ name, runs, minutes, renewed, result, good, summary }) {
    const lane = document.createElement("div");
    lane.className = "lane";
    const title = document.createElement("div");
    title.className = "lane-name";
    title.textContent = name;
    const outcome = document.createElement("div");
    outcome.className = `lane-result ${good ? "good" : "bad"}`;
    const count = document.createElement("b");
    count.textContent = `${result}×`;
    outcome.append(count, "charged");
    const drawing = svg("svg", { role: "img", "aria-label": summary });
    lane.append(title, drawing, outcome);
    lanes.append(lane);

    const width = drawing.clientWidth || 600;
    drawing.setAttribute("viewBox", `0 0 ${width} ${HEIGHT}`);
    const x = (minute) => 12 + (minute / SPAN) * (width - 24);
    const step = width < 480 ? 5 : 2.5;
    for (let minute = 0; minute <= SPAN; minute += step) {
      drawing.append(svg("line", { class: "tick", x1: x(minute), x2: x(minute), y1: 0, y2: HEIGHT - 24 }));
      if (minute % 5 === 0) {
        const anchor = minute === 0 ? "start" : minute === SPAN ? "end" : "middle";
        drawing.append(svg("text", { class: "tick-label", x: x(minute), y: HEIGHT - 8, "text-anchor": anchor }, `${minute} min`));
      }
    }
    runs.forEach((start, index) => {
      const y = 28 + index * 34;
      drawing.append(svg("rect", { class: index ? "bar second" : "bar", x: x(start), y, width: Math.max(4, x(start + minutes) - x(start)), height: 26 }));
      const label = `Worker ${index + 1} charges the card`;
      if (x(start + minutes) - x(start) > 165) drawing.append(svg("text", { class: "bar-label", x: x(start) + 10, y: y + 18 }, label));
    });
    if (runs.length > 1) {
      drawing.append(svg("line", { class: "timeout", x1: x(TIMEOUT), x2: x(TIMEOUT), y1: 8, y2: 62 }));
      drawing.append(svg("text", { class: "event", x: x(TIMEOUT) + 6, y: 18 }, "Timeout: Zeebe offers the job again"));
    }
    renewed.forEach((at) => drawing.append(svg("circle", { class: "renew", cx: x(at), cy: 66, r: 5 })));
    if (renewed.length) drawing.append(svg("text", { class: "event", x: x(0), y: 92 }, "Each circle: the orchestrator extends Zeebe's lock"));
  }

  function draw() {
    const minutes = Number(slider.value);
    output.textContent = `${minutes} min`;
    lanes.replaceChildren();
    const direct = directRuns(minutes);
    drawLane({
      name: "Worker on Zeebe directly", runs: direct, minutes, renewed: [], result: direct.length, good: direct.length === 1,
      summary: direct.length === 1 ? "The charge ends before the timeout. The card is charged once."
        : `Zeebe offers the job to another worker every 5 minutes while the first is still charging. The card is charged ${direct.length} times.`,
    });
    drawLane({
      name: "The same job behind zeebe-orch", runs: [0], minutes, renewed: renewals(minutes), result: 1, good: true,
      summary: "The orchestrator extends Zeebe's lock while the worker runs. The card is charged once.",
    });
  }

  slider.addEventListener("input", draw);
  let width = window.innerWidth;
  window.addEventListener("resize", () => {
    if (window.innerWidth !== width) { width = window.innerWidth; draw(); }
  });
  draw();
})();
