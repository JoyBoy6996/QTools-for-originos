export type TimelinePoint = {ms: number; fps: number; count?: number; observedMs?: number};

export function timelineBins(points: TimelinePoint[], elapsed: number, bucketMs?: number) {
  if (!Number.isFinite(elapsed) || elapsed <= 0) return {bins: [], width: 1};
  const nativeWidth = typeof bucketMs === 'number' && Number.isFinite(bucketMs) && bucketMs > 0;
  let width = nativeWidth ? bucketMs! : Math.max(1, elapsed / 60);
  while(elapsed/width>480)width*=2;
  const bins = Array.from({length:Math.max(1,Math.ceil(elapsed/width))},()=>({count:0,ms:0}));
  for(const p of points) {
    if(!Number.isFinite(p.ms)||p.ms<0||p.ms>elapsed||!Number.isFinite(p.fps)||p.fps<=0)continue;
    const i=Math.min(bins.length-1,Math.floor(p.ms/width));
    const n=p.count??1,ms=p.observedMs??1000/p.fps*n;
    if(!Number.isFinite(n)||!Number.isFinite(ms)||n<=0||ms<=0)continue;
    bins[i].count+=n;bins[i].ms+=ms;
  }
  return {bins,width};
}

export function splitRuns(values:(number|null)[]):number[][] {
  const runs:number[][]=[];
  let current:number[]=[];
  for(let i=0;i<values.length;i++){
    const v=values[i];
    if(v!=null&&Number.isFinite(v)&&v>=0) current.push(i);
    else if(current.length){runs.push(current);current=[];}
  }
  if(current.length)runs.push(current);
  return runs;
}
