import { init, use as registerCharts } from 'echarts/core';
import { BarChart, LineChart, PieChart, RadarChart, SankeyChart } from 'echarts/charts';
import { GridComponent, RadarComponent, LegendComponent, TooltipComponent } from 'echarts/components';
import { CanvasRenderer } from 'echarts/renderers';

registerCharts([BarChart, LineChart, PieChart, RadarChart, SankeyChart, GridComponent, RadarComponent, LegendComponent, TooltipComponent, CanvasRenderer]);

export { init };
