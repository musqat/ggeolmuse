import React from 'react';
import { formatNumberWithCommas, parseNumberFromFormatted, formatReadableWon } from '../../utils/format';

// 오른쪽에 숫자 · 소수점이 digitsAfter 개 남는 커서 자리
const caretBefore = (text: string, digitsAfter: number) => {
  let position = text.length;
  for (let left = digitsAfter; left > 0 && position > 0; position--) {
    if (text[position - 1] !== ',') left--;
  }
  return position;
};

interface NumberInputProps {
  id?: string;
  value: string;
  onChange: (value: string) => void;
  placeholder?: string;
  className?: string;
  showKoreanHint?: boolean;
  // box: 칸 아래 한글 금액, inline: 밑줄 칸 오른쪽에 읽기 쉬운 금액(감싼 줄이 flex)
  variant?: 'box' | 'inline';
  ariaLabel?: string;
  invalid?: boolean;
  describedBy?: string;
}

export const NumberInput: React.FC<NumberInputProps> = ({
  id,
  value,
  onChange,
  placeholder = '0',
  className = '',
  showKoreanHint = true,
  variant = 'box',
  ariaLabel,
  invalid,
  describedBy,
}) => {
  const [displayValue, setDisplayValue] = React.useState('');

  // value가 변경될 때 display value 업데이트
  React.useEffect(() => {
    if (value) {
      setDisplayValue(formatNumberWithCommas(value));
    } else {
      setDisplayValue('');
    }
  }, [value]);

  // 콤마를 다시 넣은 글자를 칸에 먼저 쓰고 커서를 고치던 숫자 옆에 둠(지우는 키가 콤마를 지웠으면 콤마 너머)
  const keepCaret = (e: React.ChangeEvent<HTMLInputElement>, formatted: string) => {
    const input = e.target;
    const digitsAfter = input.value.slice(input.selectionStart ?? input.value.length).replace(/[^\d.]/g, '').length;
    let caret = caretBefore(formatted, digitsAfter);
    const backward = (e.nativeEvent as InputEvent).inputType === 'deleteContentBackward';
    if (backward && formatted[caret - 1] === ',') caret--;
    input.value = formatted;
    input.setSelectionRange(caret, caret);
  };

  const handleChange = (e: React.ChangeEvent<HTMLInputElement>) => {
    const inputValue = e.target.value;

    // 숫자, 콤마, 소수점 허용
    const numericValue = inputValue.replace(/[^\d,.]/g, '');

    // 콤마 제거하고 순수 숫자만 추출 (소수점은 유지)
    const pureNumber = numericValue.replace(/,/g, '');

    // 소수점이 2개 이상이면 무시
    const dotCount = (pureNumber.match(/\./g) || []).length;
    if (dotCount > 1) return;

    // 숫자가 유효하면 state 업데이트
    if (pureNumber === '' || pureNumber === '.' || !isNaN(Number(pureNumber))) {
      const formatted = pureNumber ? formatNumberWithCommas(pureNumber) : '';
      keepCaret(e, formatted);
      onChange(pureNumber); // 부모에게는 순수 숫자 전달 (소수점 포함)
      setDisplayValue(formatted); // 화면에는 콤마 추가
    }
  };

  const handleBlur = () => {
    // blur 시 포맷 재정리
    if (value) {
      setDisplayValue(formatNumberWithCommas(value));
    }
  };

  const numericValue = parseNumberFromFormatted(value);
  const koreanWon = formatReadableWon(numericValue);

  if (variant === 'inline') {
    return (
      <>
        <input
          id={id}
          type="text"
          inputMode="decimal"
          value={displayValue}
          onChange={handleChange}
          onBlur={handleBlur}
          placeholder={placeholder}
          aria-label={ariaLabel}
          aria-invalid={invalid || undefined}
          aria-describedby={describedBy}
          className={`input-inline ${className}`.trim()}
        />
        {showKoreanHint && numericValue > 0 && (
          <span className="ml-auto pl-2.5 text-[13px] text-tx-2 whitespace-nowrap">{formatReadableWon(numericValue)}</span>
        )}
      </>
    );
  }

  return (
    <div>
      <input
        id={id}
        type="text"
        inputMode="decimal"
        value={displayValue}
        onChange={handleChange}
        onBlur={handleBlur}
        placeholder={placeholder}
        aria-label={ariaLabel}
        aria-invalid={invalid || undefined}
        aria-describedby={describedBy}
        className={className}
      />
      {showKoreanHint && numericValue > 0 && (
        <p className="text-xs text-tx-2 mt-1">
          {koreanWon}
        </p>
      )}
    </div>
  );
};
