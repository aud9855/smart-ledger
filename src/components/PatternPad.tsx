import React, { useRef, useState } from 'react';

interface PatternPadProps {
  /** 손을 뗐을 때 지나간 점 번호를 이은 문자열 (예: '0124') */
  onComplete: (pattern: string) => void;
  isError: boolean;
}

const SIZE = 240;
const CELL = SIZE / 3;
const HIT_RADIUS = 28;

const center = (index: number) => ({
  x: (index % 3) * CELL + CELL / 2,
  y: Math.floor(index / 3) * CELL + CELL / 2,
});

/** 0에서 2로 바로 그으면 사이의 1도 지나간 것으로 본다 */
function dotBetween(a: number, b: number): number | null {
  const rowSum = Math.floor(a / 3) + Math.floor(b / 3);
  const colSum = (a % 3) + (b % 3);
  return rowSum % 2 === 0 && colSum % 2 === 0 ? (rowSum / 2) * 3 + colSum / 2 : null;
}

/** 9점 패턴 입력판. 한 번 그리면 멈추므로, 다시 입력받으려면 key를 바꿔 새로 띄운다 */
export const PatternPad: React.FC<PatternPadProps> = ({ onComplete, isError }) => {
  const padRef = useRef<SVGSVGElement>(null);
  // 빠르게 그으면 렌더링 전에 다음 이벤트가 오므로 경로는 ref에 쌓고, state는 그리는 데만 쓴다
  const pathRef = useRef<number[]>([]);
  const isDrawingRef = useRef(false);
  const isDoneRef = useRef(false);
  const [path, setPath] = useState<number[]>([]);
  const [pointer, setPointer] = useState<{ x: number; y: number } | null>(null);

  const moveTo = (clientX: number, clientY: number) => {
    const rect = padRef.current!.getBoundingClientRect();
    const x = ((clientX - rect.left) / rect.width) * SIZE;
    const y = ((clientY - rect.top) / rect.height) * SIZE;
    setPointer({ x, y });

    const current = pathRef.current;
    const hit = [...Array(9).keys()].find(i => Math.hypot(center(i).x - x, center(i).y - y) <= HIT_RADIUS);
    if (hit === undefined || current.includes(hit)) return;
    const last = current[current.length - 1];
    const middle = last === undefined ? null : dotBetween(last, hit);
    if (middle !== null && !current.includes(middle)) current.push(middle);
    current.push(hit);
    setPath([...current]);
  };

  const handleDown = (e: React.PointerEvent<SVGSVGElement>) => {
    if (isDoneRef.current || isDrawingRef.current) return;
    isDrawingRef.current = true;
    e.currentTarget.setPointerCapture(e.pointerId); // 판 밖으로 나가도 계속 그릴 수 있게
    moveTo(e.clientX, e.clientY);
  };

  const handleMove = (e: React.PointerEvent<SVGSVGElement>) => {
    if (!isDrawingRef.current) return;
    const events = e.nativeEvent.getCoalescedEvents?.() ?? [];
    for (const point of events.length > 0 ? events : [e.nativeEvent]) moveTo(point.clientX, point.clientY);
  };

  const finish = (isCanceled: boolean) => {
    if (!isDrawingRef.current) return;
    isDrawingRef.current = false;
    setPointer(null);
    // 점 하나만 스친 것은 실수로 보고 무시
    if (isCanceled || pathRef.current.length < 2) {
      pathRef.current = [];
      setPath([]);
      return;
    }
    isDoneRef.current = true;
    onComplete(pathRef.current.join(''));
  };

  const color = isError ? '#ef4444' : '#4f46e5';
  const line = [...path.map(center), ...(pointer && path.length > 0 ? [pointer] : [])];

  return (
    <svg
      ref={padRef}
      viewBox={`0 0 ${SIZE} ${SIZE}`}
      className="w-60 h-60 mx-auto touch-none select-none cursor-pointer"
      role="img"
      aria-label="9점 패턴 입력판"
      onPointerDown={handleDown}
      onPointerMove={handleMove}
      onPointerUp={() => finish(false)}
      onPointerCancel={() => finish(true)}
    >
      <rect width={SIZE} height={SIZE} fill="transparent" />
      <polyline
        points={line.map(p => `${p.x},${p.y}`).join(' ')}
        fill="none"
        stroke={color}
        strokeWidth={5}
        strokeLinecap="round"
        strokeLinejoin="round"
        opacity={0.5}
      />
      {[...Array(9).keys()].map(i => {
        const isOn = path.includes(i);
        return (
          <g key={i}>
            {isOn && <circle cx={center(i).x} cy={center(i).y} r={22} fill={color} opacity={0.12} />}
            <circle cx={center(i).x} cy={center(i).y} r={isOn ? 10 : 8} fill={isOn ? color : '#cbd5e1'} />
          </g>
        );
      })}
    </svg>
  );
};
