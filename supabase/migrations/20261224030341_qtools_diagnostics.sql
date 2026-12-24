-- Anonymous daily event counts; no per-device or per-installation records.
create table public.qtools_diagnostics_daily (
  day date not null,
  app_version text not null check (length(app_version) between 1 and 40),
  device_model text not null check (device_model ~ '^([IV][0-9]{4}[A-Z]{0,3}|vivo-other|other)$'),
  android_sdk smallint not null check (android_sdk between 16 and 100),
  originos_major smallint not null check (originos_major between 0 and 30),
  tool text not null check (tool in ('FPS','Hardware','CoreSync','SystemTweaks','AppManager','AppCompiler','Shell','NetworkLock','RefreshRate','GameMode','FrameEngine','MonsterMode','RamMonitor','BatteryMonitor','ApkEditor','FileManager','PrivilegeProvider','none')),
  event text not null,
  outcome text not null,
  event_count bigint not null check (event_count between 1 and 1000000000),
  check ((event='open' and tool<>'none' and outcome='opened')
      or (event='operation' and tool<>'none' and outcome in ('success','failure','unverified','cancelled'))
      or (event='activation' and tool='PrivilegeProvider' and outcome in ('success','failure'))
      or (event='provider' and tool='PrivilegeProvider' and outcome in ('domain','shizuku'))
      or (event='crash' and outcome in ('null_pointer','illegal_state','illegal_argument','security','out_of_memory','javascript','other'))),
  primary key(day,app_version,device_model,android_sdk,originos_major,tool,event,outcome)
);
alter table public.qtools_diagnostics_daily enable row level security;
revoke all on public.qtools_diagnostics_daily from public,anon,authenticated;
grant select,insert,update,delete on public.qtools_diagnostics_daily to service_role;

create function public.qtools_record_diagnostics(p_version text,p_model text,p_sdk smallint,p_origin smallint,p_events jsonb)
returns boolean language plpgsql security invoker set search_path='' as $$
declare d date := (now() at time zone 'UTC')::date;
begin
  if p_version is null or p_version !~ '^([0-9]+(\.[0-9]+){1,3}([- ][a-z0-9.]{1,20})?|unknown)$' or length(p_version)>40
      or p_events is null or jsonb_typeof(p_events)<>'array' then return false; end if;
  if jsonb_array_length(p_events) not between 1 and 64 then return false; end if;
  if exists(select 1 from jsonb_to_recordset(p_events) as e(tool text,event text,outcome text,count integer)
      where e.count is null or e.count not between 1 and 100) then return false; end if;
  perform pg_catalog.pg_advisory_xact_lock(99313102);
  delete from public.qtools_diagnostics_daily where day<d-89;
  if (select count(*) from public.qtools_diagnostics_daily)>50000 then return false; end if;
  insert into public.qtools_diagnostics_daily(day,app_version,device_model,android_sdk,originos_major,tool,event,outcome,event_count)
  select d,p_version,p_model,p_sdk,p_origin,e.tool,e.event,e.outcome,sum(e.count)
  from jsonb_to_recordset(p_events) as e(tool text,event text,outcome text,count integer) group by e.tool,e.event,e.outcome
  on conflict(day,app_version,device_model,android_sdk,originos_major,tool,event,outcome) do update
    set event_count=least(1000000000,public.qtools_diagnostics_daily.event_count+excluded.event_count);
  return true;
end $$;
revoke all on function public.qtools_record_diagnostics(text,text,smallint,smallint,jsonb) from public,anon,authenticated;
grant execute on function public.qtools_record_diagnostics(text,text,smallint,smallint,jsonb) to service_role;

-- Share activity counts are anonymous server-side totals; no share IDs are retained in this table.
create table public.qtools_share_activity_daily (
 day date not null,
 event text not null check (event in ('created','viewed')),
 event_count bigint not null check(event_count between 1 and 1000000000),
 primary key(day,event)
);
alter table public.qtools_share_activity_daily enable row level security;
revoke all on public.qtools_share_activity_daily from public,anon,authenticated;
grant select,insert,update,delete on public.qtools_share_activity_daily to service_role;
create function public.qtools_record_share_activity(p_event text)
returns void language sql security invoker set search_path='' as $$
 delete from public.qtools_share_activity_daily where day < (now() at time zone 'UTC')::date-89;
 insert into public.qtools_share_activity_daily(day,event,event_count)
 values((now() at time zone 'UTC')::date,p_event,1)
 on conflict(day,event) do update set event_count=least(1000000000,public.qtools_share_activity_daily.event_count+1);
$$;
revoke all on function public.qtools_record_share_activity(text) from public,anon,authenticated;
grant execute on function public.qtools_record_share_activity(text) to service_role;
