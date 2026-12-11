import React, { useState } from 'react';
import { Delete } from 'lucide-react';

interface PinPadProps {
  /** 4자리를 모두 누르면 호출 */
  onComplete: (pin: string) => void;
}

const PIN_LENGTH = 4;
const KEY_CLASS =
  'h-14 rounded-2xl bg-slate-50 hover:bg-slate-100 active:bg-indigo-50 active:text-indigo-600 font-semibold text-xl text-slate-700 transition flex items-center justify-center shadow-sm border border-slate-100';

/** 4자리 숫자 입력판. 한 번 완성하면 멈추므로, 다시 입력받으려면 key를 바꿔 새로 띄운다 */
export const PinPad: React.FC<PinPadProps> = ({ onComplete }) => {
  const [pin, setPin] = useState('');
  const isDone = pin.length === PIN_LENGTH;

  const press = (num: string) => {
    if (isDone) return;
    const next = pin + num;
    setPin(next);
    if (next.length === PIN_LENGTH) onComplete(next);
  };

  return (
    <>
      <div className="flex justify-center gap-4 mb-6">
        {[...Array(PIN_LENGTH).keys()].map(idx => (
          <div
            key={idx}
            className={`w-4 h-4 rounded-full transition-all duration-200 ${
              pin.length > idx ? 'bg-indigo-600 scale-110 shadow-sm' : 'bg-slate-200'
            }`}
          />
        ))}
      </div>
      <div className="grid grid-cols-3 gap-3 max-w-[260px] mx-auto">
        {['1', '2', '3', '4', '5', '6', '7', '8', '9'].map(num => (
          <button key={num} onClick={() => press(num)} className={KEY_CLASS}>
            {num}
          </button>
        ))}
        <button
          onClick={() => !isDone && setPin('')}
          className="h-14 rounded-2xl text-xs font-semibold text-slate-400 hover:text-slate-600 flex items-center justify-center"
        >
          초기화
        </button>
        <button onClick={() => press('0')} className={KEY_CLASS}>
          0
        </button>
        <button
          onClick={() => !isDone && setPin(prev => prev.slice(0, -1))}
          className="h-14 rounded-2xl bg-slate-50 hover:bg-slate-100 text-slate-500 flex items-center justify-center transition border border-slate-100"
          title="지우기"
        >
          <Delete className="w-5 h-5" />
        </button>
      </div>
    </>
  );
};
