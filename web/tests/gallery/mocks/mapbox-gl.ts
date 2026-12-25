// Gallery only: a drawn stand-in for Mapbox, so map screens can be photographed with no tiles or network.
type Handler = (event: unknown) => void;
type Point = [number, number];
const streets = `url("data:image/svg+xml,${encodeURIComponent(
  '<svg xmlns="http://www.w3.org/2000/svg" width="220" height="180"><rect width="220" height="180" fill="#eceff1"/><rect x="128" y="96" width="70" height="60" fill="#d5e5d3"/><path d="M0 70H220M0 165H220M55 0V180M180 0V85" stroke="#fff" stroke-width="12"/><path d="M0 0L220 180" stroke="#f6d98b" stroke-width="8"/></svg>',
)}")`;

function box(map: Map, className: string) {
  const element = document.createElement("div");
  element.className = className;
  map.getContainer().append(element);
  return element;
}

class Map {
  private handlers: Record<string, Handler[]> = {};
  private sources: Record<string, { setData(data: unknown): void }> = {};
  private layers = new Set<string>();
  private canvas: HTMLElement;
  private parts: HTMLElement[] = [];
  private host: HTMLElement;
  constructor(options: { container: HTMLElement }) {
    this.host = options.container;
    this.canvas = box(this, "mapboxgl-canvas-container");
    this.canvas.style.cssText = `position:absolute;inset:0;background:${streets}`;
    this.parts.push(this.canvas);
    window.setTimeout(() => ["style.load", "load", "idle"].forEach((type) => this.emit(type)), 50);
  }
  private emit(type: string, event: unknown = {}) { (this.handlers[type] ?? []).forEach((handler) => handler(event)); }
  on(type: string, second: unknown, third?: Handler) {
    const handler = (third ?? second) as Handler;
    (this.handlers[type] ??= []).push(handler);
    return this;
  }
  once(type: string, handler: Handler) { return this.on(type, handler); }
  off() { return this; }
  getContainer() { return this.host; }
  getCanvas() { return this.canvas; }
  addControl(control: { onAdd(map: Map): HTMLElement }) { this.parts.push(control.onAdd(this)); return this; }
  addSource(id: string, source: { data?: unknown }) {
    const layer = box(this, "gallery-map-points");
    layer.style.cssText = "position:absolute;inset:0;pointer-events:none";
    this.parts.push(layer);
    const draw = (data: unknown) => {
      const features = (data as { features?: { properties?: { active?: boolean } }[] })?.features ?? [];
      layer.replaceChildren(...features.map((feature, index) => {
        const dot = document.createElement("span");
        dot.style.cssText = `position:absolute;left:${45 + index * 14}%;top:${42 + index * 16}%;width:20px;height:20px;border-radius:50%;border:3px solid #fff;box-shadow:0 1px 6px #0006;background:${feature.properties?.active ? "#e53935" : "#c52b25"}`;
        return dot;
      }));
    };
    draw(source.data);
    this.sources[id] = { setData: draw };
    return this;
  }
  getSource(id: string) { return this.sources[id]; }
  addLayer(layer: { id: string }) { this.layers.add(layer.id); return this; }
  getLayer(id: string) { return this.layers.has(id) ? { id } : undefined; }
  isStyleLoaded() { return true; }
  setStyle() { return this; }
  setPaintProperty() { return this; }
  setFilter() { return this; }
  setLayoutProperty() { return this; }
  setConfigProperty() { return this; }
  hasImage() { return true; }
  addImage() { return this; }
  jumpTo() { return this; }
  easeTo() { return this; }
  flyTo() { return this; }
  fitBounds() { return this; }
  setCenter() { return this; }
  getZoom() { return 12; }
  resize() { return this; }
  remove() { this.parts.forEach((part) => part.remove()); }
}

class Marker {
  private element: HTMLElement;
  private point = { lng: 0, lat: 0 };
  constructor(options: { element?: HTMLElement; color?: string } = {}) {
    this.element = options.element ?? document.createElement("div");
    if (!options.element) this.element.style.cssText = `width:22px;height:30px;border-radius:50% 50% 50% 0;transform:rotate(-45deg);background:${options.color ?? "#175438"};border:2px solid #fff`;
    this.element.style.position = "absolute";
    this.element.style.left = "50%";
    this.element.style.top = "45%";
  }
  getElement() { return this.element; }
  setLngLat([lng, lat]: Point) { this.point = { lng, lat }; return this; }
  getLngLat() { return { ...this.point, wrap: () => this.point }; }
  addTo(map: Map) { map.getContainer().append(this.element); return this; }
  on() { return this; }
  remove() { this.element.remove(); return this; }
}

class NavigationControl {
  onAdd(map: Map) {
    const element = box(map, "mapboxgl-ctrl-top-right");
    element.innerHTML = '<div class="mapboxgl-ctrl mapboxgl-ctrl-group"><button type="button" aria-label="Zoom in">+</button><button type="button" aria-label="Zoom out">-</button></div>';
    return element;
  }
}
class Popup {
  setLngLat() { return this; }
  setDOMContent() { return this; }
  setText() { return this; }
  addTo() { return this; }
  remove() { return this; }
}
class LngLatBounds { extend() { return this; } }

export default { supported: () => true, Map, Marker, NavigationControl, Popup, LngLatBounds };
