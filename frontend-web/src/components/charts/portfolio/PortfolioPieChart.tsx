import React, { useState } from "react";
import { formatShares, formatUsd, formatUsdPrice } from "../../../utils/format";

export interface PieChartData {
  symbol: string;
  value: number;
  color: string;
  quantity?: number;
  currentPrice?: number;
}

interface PortfolioPieChartProps {
  data: PieChartData[];
}

const PortfolioPieChart: React.FC<PortfolioPieChartProps> = ({ data }) => {
  const [hoveredIndex, setHoveredIndex] = useState<number | null>(null);
  const [mousePosition, setMousePosition] = useState({ x: 0, y: 0 });

  if (!data || data.length === 0) {
    return (
      <div className="flex items-center justify-center h-64 text-tx-3">
        <div className="text-center">
          <div className="text-4xl mb-2"></div>
          <p>데이터가 없습니다</p>
        </div>
      </div>
    );
  }

  // 총합 계산
  const total = data.reduce((sum, item) => sum + item.value, 0);

  if (total === 0) {
    return (
      <div className="flex items-center justify-center h-64 text-tx-3">
        <div className="text-center">
          <div className="text-4xl mb-2"></div>
          <p>데이터가 없습니다</p>
        </div>
      </div>
    );
  }

  // 금액순으로 받은 순서 그대로 그림(이웃 조각 색이 갈리게)
  // 앞 다섯 개만 따로, 나머지는 ETC 로 묶음
  const top5 = data.slice(0, 5);
  const others = data.slice(5);

  // 기타(ETC) 항목이 있으면 추가
  const chartData = [...top5];
  if (others.length > 0) {
    const othersTotalValue = others.reduce((sum, item) => sum + item.value, 0);
    chartData.push({
      symbol: "ETC",
      value: othersTotalValue,
      color: "var(--alloc-etc)",
    });
  }

  // SVG 원형 차트 생성
  const size = 280;
  const center = size / 2;
  // 툴팁 크기(네 줄 높이, SVG 가 overflow hidden 이라 안쪽에 둠)
  const tooltipWidth = 200;
  const tooltipHeight = 120;
  const radius = size / 2 - 20;

  let currentAngle = -90; // 12시 방향부터 시작

  const slices = chartData.map((item) => {
    const percentage = (item.value / total) * 100;
    const angle = (percentage / 100) * 360;

    // 원호 그리기
    const startAngle = currentAngle;
    const endAngle = currentAngle + angle;

    // 좌표 계산
    const x1 = center + radius * Math.cos((startAngle * Math.PI) / 180);
    const y1 = center + radius * Math.sin((startAngle * Math.PI) / 180);
    const x2 = center + radius * Math.cos((endAngle * Math.PI) / 180);
    const y2 = center + radius * Math.sin((endAngle * Math.PI) / 180);

    // 큰 호인지 확인
    const largeArcFlag = angle > 180 ? 1 : 0;

    // Path 생성
    const pathData =
      angle >= 359.99
        ? [
            `M ${center} ${center - radius}`,
            `A ${radius} ${radius} 0 1 1 ${center} ${center + radius}`,
            `A ${radius} ${radius} 0 1 1 ${center} ${center - radius}`,
            "Z",
          ].join("")
        : [
            `M ${center} ${center}`,
            `L ${x1} ${y1}`,
            `A ${radius} ${radius} 0 ${largeArcFlag} 1 ${x2} ${y2}`,
            "Z",
          ].join("");

    currentAngle = endAngle;

    return {
      path: pathData,
      color: item.color,
      symbol: item.symbol,
      value: item.value,
      quantity: item.quantity,
      currentPrice: item.currentPrice,
      percentage: percentage.toFixed(1),
    };
  });

  // 커서 오른쪽, 넘치면 왼쪽으로 돌린 뒤 SVG 안으로 자름
  const clamp = (v: number, min: number, max: number) => Math.min(Math.max(v, min), max);
  const tooltipX = clamp(
    mousePosition.x + 10 + tooltipWidth <= size ? mousePosition.x + 10 : mousePosition.x - 10 - tooltipWidth,
    0,
    size - tooltipWidth,
  );
  const tooltipY = clamp(mousePosition.y - 40, 0, size - tooltipHeight);

  const handleMouseMove = (e: React.MouseEvent<SVGPathElement>) => {
    const svg = e.currentTarget.ownerSVGElement;
    if (svg) {
      const rect = svg.getBoundingClientRect();
      setMousePosition({
        x: e.clientX - rect.left,
        y: e.clientY - rect.top,
      });
    }
  };

  return (
    <div className="flex flex-col md:flex-row gap-8 items-center md:items-start">
      {/* 왼쪽: 파이 차트 */}
      <div className="relative flex-shrink-0">
        <svg
          width={size}
          height={size}
          viewBox={`0 0 ${size} ${size}`}
          className="drop-shadow-md"
        >
          {slices.map((slice, index) => (
            <g key={index}>
              <path
                data-testid="pie-slice"
                d={slice.path}
                fill={slice.color}
                stroke="rgb(var(--bg-surface))"
                strokeWidth={2}
                className="transition-all duration-200 cursor-pointer"
                style={{
                  transform:
                    hoveredIndex === index ? "scale(1.05)" : "scale(1)",
                  transformOrigin: "center",
                }}
                onMouseEnter={() => setHoveredIndex(index)}
                onMouseLeave={() => setHoveredIndex(null)}
                onMouseMove={handleMouseMove}
              />
            </g>
          ))}

          {/* 툴팁 */}
          {hoveredIndex !== null && (
            <g>
              <foreignObject
                x={tooltipX}
                y={tooltipY}
                width={tooltipWidth}
                height={tooltipHeight}
                style={{ pointerEvents: "none" }}
              >
                <div className="bg-elevated text-tx-1 px-3 py-2 rounded-lg shadow-lg text-sm">
                  <div className="font-semibold">
                    {slices[hoveredIndex].symbol}
                  </div>
                  <div className="text-xs mt-1">
                    <div>금액: {formatUsd(slices[hoveredIndex].value)}</div>
                    {slices[hoveredIndex].quantity && (
                      <div>수량: {formatShares(slices[hoveredIndex].quantity)}</div>
                    )}
                    {slices[hoveredIndex].currentPrice && (
                      <div>
                        가격: {formatUsdPrice(slices[hoveredIndex].currentPrice)}
                      </div>
                    )}
                    <div>비중: {slices[hoveredIndex].percentage}%</div>
                  </div>
                </div>
              </foreignObject>
            </g>
          )}
        </svg>
      </div>

      {/* 오른쪽: 자산 목록 (상위 5개 + ETC) */}
      <div className="flex-1 w-full">
        <div className="space-y-3">
          {chartData.map((item, index) => {
            const percentage = ((item.value / total) * 100).toFixed(1);
            const isHovered = hoveredIndex === index;

            return (
              <div
                key={index}
                className={`flex items-center justify-between p-3 rounded-lg transition-all duration-200 ${
                  isHovered ? "bg-elevated" : "bg-surface"
                }`}
              >
                <div className="flex items-center gap-3 flex-1 mr-6">
                  <div
                    className="w-4 h-4 rounded-full flex-shrink-0"
                    style={{ backgroundColor: item.color }}
                  ></div>
                  <div className="font-medium text-tx-1">{item.symbol}</div>
                </div>
                <div className="font-semibold text-tx-1 flex-shrink-0">
                  {percentage}%
                </div>
              </div>
            );
          })}
        </div>
      </div>
    </div>
  );
};

export default PortfolioPieChart;
