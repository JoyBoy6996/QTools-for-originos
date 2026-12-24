-- No user accounts, device identifiers, activity tracking or publicly readable tables.
create table public.qtools_shared_reports (
  id uuid primary key,
  token_hash text not null check (token_hash ~ '^[0-9a-f]{64}$'),
  pdf_base64 text not null check (length(pdf_base64) between 8 and 2796204),
  created_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '30 days')
);
create index qtools_shared_reports_expiry_idx on public.qtools_shared_reports(expires_at);
create table public.qtools_download_stats (
  day date not null,
  asset_id bigint not null,
  release_tag text not null,
  asset_name text not null,
  link_requests bigint not null default 0,
  github_download_count bigint not null default 0,
  observed_at timestamptz not null default now(),
  primary key(day,asset_id)
);
-- Temporary keyed hashes of network addresses, rotated hourly. No raw addresses saved.
create table public.qtools_rate_limits (
  bucket timestamptz not null,
  scope text not null,
  hits integer not null default 0,
  primary key(bucket,scope)
);
alter table public.qtools_shared_reports enable row level security;
alter table public.qtools_download_stats enable row level security;
alter table public.qtools_rate_limits enable row level security;
revoke all on public.qtools_shared_reports,public.qtools_download_stats,public.qtools_rate_limits from public,anon,authenticated;
grant select,insert,update,delete on public.qtools_shared_reports,public.qtools_download_stats,public.qtools_rate_limits to service_role;
-- The edge function alone calls these invoker functions using its server-side service role.
create function public.qtools_allow_request(p_scope text,p_limit integer)
returns boolean language plpgsql security invoker set search_path='' as $$
declare n integer; b timestamptz := date_trunc('hour',now());
begin
  delete from public.qtools_rate_limits where bucket < b - interval '1 hour';
  insert into public.qtools_rate_limits(bucket,scope,hits) values(b,p_scope,1)
  on conflict(bucket,scope) do update set hits=public.qtools_rate_limits.hits+1
  where public.qtools_rate_limits.hits < p_limit returning hits into n;
  return n is not null;
end $$;
create function public.qtools_create_share(p_id uuid,p_hash text,p_pdf text)
returns text language plpgsql security invoker set search_path='' as $$
declare old_hash text; used_bytes bigint;
begin
  perform pg_catalog.pg_advisory_xact_lock(99313101);
  delete from public.qtools_shared_reports where expires_at <= now();
  select token_hash into old_hash from public.qtools_shared_reports where id=p_id;
  if found then
    if old_hash=p_hash then return 'existing'; else return 'conflict'; end if;
  end if;
  if p_pdf is null then return 'missing'; end if;
  -- 120 MiB of encoded report data, guarding the free-tier database against upload abuse.
  select coalesce(sum(length(pdf_base64)),0) into used_bytes from public.qtools_shared_reports;
  if used_bytes+length(p_pdf)>125829120 then return 'capacity'; end if;
  insert into public.qtools_shared_reports(id,token_hash,pdf_base64) values(p_id,p_hash,p_pdf);
  return 'created';
end $$;
create function public.qtools_record_download(p_asset bigint,p_tag text,p_name text,p_count bigint)
returns void language sql security invoker set search_path='' as $$
  insert into public.qtools_download_stats(day,asset_id,release_tag,asset_name,link_requests,github_download_count)
  values((now() at time zone 'UTC')::date,p_asset,p_tag,p_name,1,p_count)
  on conflict(day,asset_id) do update set
    link_requests=public.qtools_download_stats.link_requests+1,
    github_download_count=greatest(public.qtools_download_stats.github_download_count,excluded.github_download_count),
    observed_at=now();
$$;
revoke all on function public.qtools_allow_request(text,integer),public.qtools_create_share(uuid,text,text),public.qtools_record_download(bigint,text,text,bigint) from public,anon,authenticated;
grant execute on function public.qtools_allow_request(text,integer),public.qtools_create_share(uuid,text,text),public.qtools_record_download(bigint,text,text,bigint) to service_role;
