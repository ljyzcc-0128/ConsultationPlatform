import ReactECharts from 'echarts-for-react';
import * as echarts from 'echarts';
import worldGeo from '../assets/world.geo.json';

/**
 * 世界地图图表（独立懒加载 chunk）：
 * ECharts 5 起不再内置地图数据，这里在模块加载时注册一次 world 地图（Natural Earth 国家边界）。
 * 由调用方通过 React.lazy 引入，避免 1MB GeoJSON 进入主包。
 */
echarts.registerMap('world', worldGeo as never);

export default function WorldMapChart({
  option,
  height = 300,
  onEvents,
}: {
  option: Record<string, unknown>;
  height?: number;
  /** echarts 事件回调（点击区域联动筛选） */
  onEvents?: Record<string, (params: { name: string; data?: { cn?: string } }) => void>;
}) {
  return (
    <ReactECharts
      option={option}
      notMerge
      lazyUpdate
      style={{ height, width: '100%' }}
      opts={{ renderer: 'svg' }}
      onEvents={onEvents}
    />
  );
}
