import { element } from './common.js';

const HEIGHT = 240;
const TOP = 12;
const BOTTOM = 26;
const MAX_BAR = 24;
const MIN_LABEL_SPACE = 70;

/**
 * Draws stacked columns.
 * Columns are { label, title, values } with one value per series; series are { name, color }, from the bottom up,
 * where color is a CSS class. Hovering a column, or the arrow keys, show its values.
 */
export function columnChart(description, series, columns) {
  const tooltip = element('div', { className: 'tooltip', hidden: true, role: 'status' });
  const plot = element('div', { className: 'plot' });
  const legend = element('div', { className: 'legend' }, ...series.map(({ name, color }) =>
    element('span', {}, element('i', { className: color }), name)));
  const totals = columns.map(({ values }) => values.reduce((sum, value) => sum + value, 0));
  const step = niceStep(Math.max(...totals, 1) / 4);
  const top = Math.max(1, Math.ceil(Math.max(...totals, 1) / step)) * step;
  const tick = value => value.toLocaleString(undefined, top >= 10000 ? { notation: 'compact' } : {});
  let chosen = -1;
  let choose = () => {};

  const draw = () => {
    const width = plot.clientWidth;
    if (!width) return;
    const left = Math.max(...range(0, top, step).map(value => tick(value).length)) * 8 + 12;
    const slot = (width - left) / columns.length;
    const bar = Math.max(1, Math.min(MAX_BAR, slot > 6 ? slot - 3 : slot * .7));
    const y = value => TOP + (HEIGHT - TOP - BOTTOM) * (1 - value / top);
    const svg = shape('svg', { width, height: HEIGHT, role: 'img', tabindex: 0, 'aria-label': `${description}. Use the arrow keys to read each column.` });

    for (const value of range(0, top, step)) {
      svg.append(shape('line', { class: value ? 'grid' : 'axis', x1: left, x2: width, y1: y(value), y2: y(value) }),
        shape('text', { x: left - 8, y: y(value) + 4, 'text-anchor': 'end' }, tick(value)));
    }
    const every = Math.ceil(MIN_LABEL_SPACE / slot);
    const groups = columns.map(({ label, values }, index) => {
      const middle = left + slot * (index + .5);
      if (index % every === 0 && middle + 24 < width) {
        svg.append(shape('text', { x: Math.max(middle, left + 18), y: HEIGHT - 8, 'text-anchor': 'middle' }, label));
      }
      const group = shape('g', {});
      const last = values.findLastIndex(value => value > 0);
      let below = 0;
      values.forEach((value, part) => {
        if (value > 0) {
          const gap = below > 0 ? 2 : 0; // Keeps the parts of a column apart.
          const start = y(below) - gap;
          const end = Math.min(y(below + value), start - 1); // Small values stay visible.
          group.append(shape('path', { class: series[part].color, d: column(middle - bar / 2, bar, start, end, part === last) }));
        }
        below += value;
      });
      const target = shape('rect', { class: 'target', x: left + slot * index, y: 0, width: slot, height: HEIGHT - BOTTOM });
      target.onpointerenter = () => choose(index);
      group.append(target);
      svg.append(group);
      return group;
    });

    choose = index => {
      groups[chosen]?.classList.remove('chosen');
      chosen = index;
      tooltip.hidden = index < 0;
      if (index < 0) return;
      groups[index].classList.add('chosen');
      tooltip.replaceChildren(element('div', { textContent: columns[index].title }),
        ...series.map(({ name, color }, part) => element('div', {}, element('i', { className: color }),
          element('strong', { textContent: columns[index].values[part].toLocaleString() }), ` ${name}`)));
      const middle = left + slot * (index + .5);
      const room = tooltip.offsetWidth + 16;
      tooltip.style.left = `${Math.max(0, middle + room < width ? middle + 16 : middle - room)}px`;
    };
    svg.onpointerleave = () => choose(-1);
    svg.onblur = () => choose(-1);
    svg.onkeydown = event => {
      const next = { ArrowLeft: chosen < 0 ? columns.length - 1 : chosen - 1, ArrowRight: chosen + 1, Home: 0, End: columns.length - 1 }[event.key];
      if (event.key === 'Escape') choose(-1);
      if (next === undefined) return;
      event.preventDefault();
      choose(Math.min(Math.max(next, 0), columns.length - 1));
    };
    chosen = -1;
    tooltip.hidden = true;
    plot.replaceChildren(svg, tooltip);
  };

  let drawn = 0;
  new ResizeObserver(() => {
    if (plot.clientWidth === drawn) return;
    drawn = plot.clientWidth;
    draw();
  }).observe(plot);
  return element('figure', { className: 'chart' }, legend, plot);
}

/** A column with round corners at the top end only. */
function column(x, width, start, end, round) {
  const r = round ? Math.min(4, width / 2, start - end) : 0;
  return `M${x},${start}V${end + r}Q${x},${end} ${x + r},${end}H${x + width - r}Q${x + width},${end} ${x + width},${end + r}V${start}Z`;
}

/** The next 1, 2 or 5 with zeros behind it. */
function niceStep(rough) {
  const power = 10 ** Math.floor(Math.log10(Math.max(rough, 1)));
  return [1, 2, 5, 10].find(factor => factor * power >= rough) * power;
}

function range(from, to, step) {
  return Array.from({ length: Math.round((to - from) / step) + 1 }, (_, index) => from + index * step);
}

function shape(tag, attributes, text = '') {
  const node = document.createElementNS('http://www.w3.org/2000/svg', tag);
  for (const [name, value] of Object.entries(attributes)) node.setAttribute(name, value);
  node.append(text);
  return node;
}
