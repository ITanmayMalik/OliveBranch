// New accounts: the numbered olive branch that grows with every finished step, the same as in the phone app.
import { useLayoutEffect, useMemo, useRef, useState } from "react";
import { BRANCH_HEIGHT, branchShape, type LeafShape } from "./branch-shape";

function Leaf({ shape, reached }: { shape: LeafShape; reached: boolean }) {
  return (
    <g className="branch-leaf" data-reached={reached}>
      <path d={shape.d} />
      <path d={shape.vein} />
    </g>
  );
}

/** `step` counts from 0. `ready` is true once everything needed on this step is filled in. */
export function BranchProgress({ step, steps, ready = false, filled, needed, pageComplete }: { step: number; steps: number; ready?: boolean; filled: number; needed: number; pageComplete?: boolean[] }) {
  const holder = useRef<HTMLDivElement>(null);
  const [width, setWidth] = useState(360);
  useLayoutEffect(() => {
    const box = holder.current;
    if (!box) return;
    const measure = () => { if (box.clientWidth > 0) setWidth(box.clientWidth); };
    measure();
    if (typeof ResizeObserver === "undefined") return;
    const watcher = new ResizeObserver(measure);
    watcher.observe(box);
    return () => watcher.disconnect();
  }, []);
  const shape = useMemo(() => branchShape(steps, width), [steps, width]);
  const complete = ready && step >= steps - 1;
  return (
    <div className="branch-progress" role="progressbar" aria-label="Account setup" aria-valuemin={0} aria-valuemax={needed} aria-valuenow={filled}
      aria-valuetext={`Step ${step + 1} of ${steps}, ${filled} of ${needed} required`}>
      <div ref={holder} className="branch-drawing" aria-hidden="true">
        <svg viewBox={`0 0 ${width} ${BRANCH_HEIGHT}`} width={width} height={BRANCH_HEIGHT} focusable="false">
          <g className="branch-wood">
            <path d={shape.lead} strokeWidth={2.4} data-reached />
            <Leaf shape={shape.leadLeaf} reached />
            {shape.wood.map((d, gap) => (
              <g key={gap}>
                <path d={d} strokeWidth={2.4} data-reached={false} />
                <path className="branch-growth" d={d} pathLength={1} strokeWidth={2.4} data-reached={gap < step || complete} />
              </g>
            ))}
            {shape.twigs.map(({ stem, fork, gap, leaf }, index) => (
              <g key={index} data-reached={gap < step || complete}>
                <path d={stem} strokeWidth={1.2} />
                <path d={fork} strokeWidth={1.1} />
                <Leaf shape={leaf} reached={gap < step || complete} />
              </g>
            ))}
            <path d={shape.tip} strokeWidth={1.8} data-reached={complete} />
            {shape.tipLeaves.map((leaf, index) => <Leaf key={index} shape={leaf} reached={complete} />)}
            {shape.stalks.map((d, index) => <path key={`s${index}`} d={d} strokeWidth={1.8} data-reached={index <= step || Boolean(pageComplete?.[index])} />)}
          </g>
        </svg>
        {shape.olives.map(({ x, y, side }, index) => (
          <span key={index} className="branch-olive" data-done={index < step || (index === step && ready)} data-active={index === step}
            style={{ left: x, top: y, rotate: `${side * -18}deg` }}><b style={{ rotate: `${side * 18}deg` }}>{index + 1}</b></span>
        ))}
      </div>
      <p className="branch-count" aria-hidden="true"><strong>Step {step + 1} of {steps}</strong><span>{filled} of {needed} required</span></p>
    </div>
  );
}
