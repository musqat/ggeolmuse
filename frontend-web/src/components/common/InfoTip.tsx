import { useId, useState } from 'react';
import { Info } from 'lucide-react';

interface InfoTipProps {
  // 설명할 이름(변동성 등)
  name: string;
  // 뜻과 값 풀이(한 줄에 하나)
  lines: string[];
}

// 이름 옆 ⓘ: 올리거나 누르면 설명을 띄움(Esc · 다른 곳으로 가면 닫힘)
export const InfoTip = ({ name, lines }: InfoTipProps) => {
  const id = useId();
  const [hovered, setHovered] = useState(false);
  const [pinned, setPinned] = useState(false);
  const open = hovered || pinned;
  const close = () => {
    setHovered(false);
    setPinned(false);
  };

  return (
    <span className="relative inline-flex align-middle" onMouseEnter={() => setHovered(true)} onMouseLeave={() => setHovered(false)}>
      <button
        type="button"
        aria-label={`${name} 설명`}
        aria-expanded={open}
        aria-describedby={open ? id : undefined}
        onClick={(event) => {
          // 누른 단추에 포커스를 주지 않는 브라우저에서도 다른 곳을 누르면 닫힘
          event.currentTarget.focus();
          setPinned(!pinned);
        }}
        onBlur={close}
        onKeyDown={(event) => event.key === 'Escape' && close()}
        className="-my-2 inline-flex h-8 w-7 items-center justify-center rounded-full text-tx-3 hover:text-tx-1 sm:h-7 sm:w-6"
      >
        <Info aria-hidden className="h-3.5 w-3.5" />
      </button>
      {open && (
        <span
          id={id}
          role="tooltip"
          className="absolute -left-16 top-full z-20 mt-1 block w-64 max-w-[70vw] space-y-1.5 whitespace-normal rounded-lg border border-line-strong bg-elevated p-3 text-left text-xs font-normal leading-relaxed text-tx-1 shadow-lg [word-break:keep-all]"
        >
          {lines.map((line) => (
            <span key={line} className="block">
              {line}
            </span>
          ))}
        </span>
      )}
    </span>
  );
};
