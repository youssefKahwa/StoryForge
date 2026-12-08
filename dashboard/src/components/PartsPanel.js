import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Alert, Button, Empty, Input, Popconfirm, Radio, Space, Spin, Typography,
} from 'antd';
import { CaretRightOutlined, CheckOutlined, RedoOutlined, RollbackOutlined } from '@ant-design/icons';
import { FormattedMessage, useIntl } from 'react-intl';
import { useDispatch, useSelector } from 'react-redux';
import ApiRoutes from '../api/ApiRoutes';
import useNotify from '../hooks/useNotify';
import { fetchParts, partAction, selectParts } from '../store/revisions/revisionsSlice';
import { fetchRun } from '../store/runs/runsSlice';
import { clock, parseClock, relativeTime } from '../utils/time';
import { releaseVideos } from '../utils/video';

const LOOKS = ['auto', 'clips', 'animation'];
const KINDS = ['footage', 'animated_scene', 'animated_text', 'real_media', 'ai_picture', 'map', 'host'];

/** The index of the part on screen at a time of the video (the part before it while the channel intro plays). */
export const partAt = (parts, seconds) => {
  let index = 0;
  parts.forEach((part, i) => {
    if (seconds >= part.start - 0.01) index = i;
  });
  return index;
};

/** Every part the typed times touch by more than a moment. */
export const partsBetween = (parts, from, to) => {
  const inside = parts.map((part, i) => ({ i, shared: Math.min(part.end, to) - Math.max(part.start, from) }))
    .filter((p) => p.shared > 0.25);
  return inside.length ? [inside[0].i, inside[inside.length - 1].i] : [partAt(parts, from), partAt(parts, from)];
};

/**
 * The finished video cut into its parts: pick the first and the last one, get new pictures for those only, compare
 * the old and the new video, then keep it or go back.
 */
const PartsPanel = ({ run, videoUrl, busy }) => {
  const intl = useIntl();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const notify = useNotify();
  const dispatch = useDispatch();
  const player = useRef(null);
  const stopAt = useRef(null);
  const resumeAt = useRef(null);
  const data = useSelector(selectParts(run.id));
  const [range, setRange] = useState(null);
  const [typed, setTyped] = useState({ from: '', to: '' });
  const [look, setLook] = useState('auto');
  const [note, setNote] = useState('');
  const [side, setSide] = useState('new');
  const [sending, setSending] = useState(false);

  useEffect(() => {
    dispatch(fetchParts({ runId: run.id, onFail: () => {} }));
  }, [dispatch, run.id, run.status]);

  const parts = useMemo(() => (data ? data.parts : []), [data]);
  const change = data ? data.change : null;

  useEffect(() => {
    if (change) {
      setLook(change.look);
      setNote(change.note || '');
    }
  }, [change && change.attempt, change && change.shot]);

  if (!data) {
    return <Empty description={<FormattedMessage id="parts.notReady" />} />;
  }

  const interval = (() => {
    if (change) return { start: change.start, end: change.end };
    return range ? { start: parts[range[0]].start, end: parts[range[1]].end } : null;
  })();
  const inside = (part) => interval && part.start >= interval.start - 0.02 && part.end <= interval.end + 0.02;
  const source = change && change.ready && side === 'old' ? ApiRoutes.oldVideo(run.id, change.attempt) : videoUrl;

  // The same for the same pictures, so going back shows the old ones again.
  const pictures = [run.finishedAt, data.versions.length ? data.versions[data.versions.length - 1].number : 0,
    change ? change.attempt : 0, change && change.ready ? 1 : 0].join('_');

  const choose = (a, b) => {
    const next = [Math.min(a, b), Math.max(a, b)];
    setRange(next);
    setTyped({ from: clock(parts[next[0]].start), to: clock(parts[next[1]].end) });
  };

  const seek = (seconds, play, until) => {
    const video = player.current;
    if (!video) return;
    stopAt.current = until == null ? null : until;
    video.currentTime = seconds + 0.03;
    if (play) video.play().catch(() => {});
  };

  const click = (index) => {
    if (busy) return;
    if (!change) {
      // The first click starts an interval, the second ends it, the third starts over.
      if (range && range[0] === range[1] && range[0] !== index) choose(range[0], index);
      else choose(index, index);
    }
    seek(parts[index].start, false);
  };

  const applyTyped = () => {
    const from = parseClock(typed.from);
    const to = parseClock(typed.to);
    if (from == null || to == null || to <= from) {
      notify.error(t('parts.badTimes'));
      return;
    }
    choose(...partsBetween(parts, from, to));
    seek(from, false);
  };

  const markNow = () => {
    const video = player.current;
    if (!video) return;
    video.pause();
    const index = partAt(parts, video.currentTime);
    choose(index, index);
  };

  /** Old and New show the same moment, so the two can be compared. */
  const swap = (next) => {
    const video = player.current;
    resumeAt.current = video ? { at: interval.start, play: !video.paused } : null;
    setSide(next);
  };

  const send = (action, body, message) => {
    const release = releaseVideos(player.current);
    setSending(true);
    dispatch(partAction({
      runId: run.id,
      action,
      body,
      onSuccess: () => {
        release();
        setSending(false);
        setSide('new');
        if (action !== 'again') setRange(null);
        dispatch(fetchRun({ id: run.id }));
        notify.success(t(message));
      },
      onFail: (error) => {
        release();
        setSending(false);
        notify.error(t('error.request', { message: error.message }));
      },
    }));
  };

  const times = interval ? { from: clock(interval.start), to: clock(interval.end) } : {};
  const choices = (
    <>
      <Radio.Group value={look} onChange={(e) => setLook(e.target.value)} className="part-looks" disabled={busy || sending}>
        {LOOKS.map((value) => (
          <Radio value={value} key={value}>
            <FormattedMessage id={`parts.look.${value}`} />
          </Radio>
        ))}
      </Radio.Group>
      <Input.TextArea rows={2} value={note} maxLength={1900} onChange={(e) => setNote(e.target.value)}
        placeholder={t('parts.notePlaceholder')} aria-label={t('parts.note')} disabled={busy || sending} />
    </>
  );

  const controls = (() => {
    if (change && busy) {
      return (
        <Alert type="info" showIcon icon={<Spin size="small" />} message={t('parts.working', times)}
          description={<FormattedMessage id="parts.workingText" />} />
      );
    }
    if (change) {
      return (
        <Space direction="vertical" className="full-width" size="middle">
          {change.ready ? (
            <>
              <Alert type="success" showIcon message={t('parts.ready', times)}
                description={change.kept ? t('parts.kept', { count: change.kept }) : null} />
              <Space wrap>
                <Radio.Group value={side} onChange={(e) => swap(e.target.value)} buttonStyle="solid" optionType="button"
                  options={[{ value: 'old', label: t('parts.old') }, { value: 'new', label: t('parts.new') }]} />
                <Button icon={<CaretRightOutlined />} onClick={() => seek(interval.start, true, interval.end)}>
                  <FormattedMessage id="parts.play" />
                </Button>
              </Space>
            </>
          ) : (
            <Alert type="warning" showIcon message={t('parts.failed', times)} description={run.statusReason} />
          )}
          <Space wrap>
            {change.ready && (
              <Button type="primary" icon={<CheckOutlined />} loading={sending} onClick={() => send('keep', undefined, 'parts.keptDone')}>
                <FormattedMessage id="parts.keep" />
              </Button>
            )}
            <Button icon={<RollbackOutlined />} loading={sending} onClick={() => send('back', undefined, 'parts.backDone')}>
              <FormattedMessage id="parts.back" />
            </Button>
          </Space>
          <div className="part-again">
            <Typography.Text strong><FormattedMessage id="parts.againTitle" /></Typography.Text>
            {choices}
            <Button icon={<RedoOutlined />} loading={sending} onClick={() => send('again', { look, note }, 'parts.started')}>
              <FormattedMessage id="parts.again" />
            </Button>
          </div>
        </Space>
      );
    }
    return (
      <Space direction="vertical" className="full-width" size="middle">
        <Typography.Text strong>
          {range ? t('parts.chosen', { ...times, count: range[1] - range[0] + 1 }) : t('parts.pick')}
        </Typography.Text>
        <Space wrap>
          <Input className="part-time" value={typed.from} placeholder="0:30" aria-label={t('parts.from')}
            addonBefore={t('parts.from')} onChange={(e) => setTyped({ ...typed, from: e.target.value })} onPressEnter={applyTyped} />
          <Input className="part-time" value={typed.to} placeholder="0:42" aria-label={t('parts.to')}
            addonBefore={t('parts.to')} onChange={(e) => setTyped({ ...typed, to: e.target.value })} onPressEnter={applyTyped} />
          <Button onClick={applyTyped} disabled={!typed.from || !typed.to}><FormattedMessage id="parts.useTimes" /></Button>
        </Space>
        <Button icon={<CaretRightOutlined />} disabled={!range} onClick={() => seek(interval.start, true, interval.end)}>
          <FormattedMessage id="parts.play" />
        </Button>
        {choices}
        <Button type="primary" loading={sending} disabled={!range || busy}
          onClick={() => send('change', {
            shot: parts[range[0]].shot, lastShot: parts[range[1]].lastShot, look, note,
          }, 'parts.started')}>
          {range ? t('parts.change', times) : t('parts.changeNone')}
        </Button>
      </Space>
    );
  })();

  return (
    <div className="parts">
      <div className="parts-top">
        <div className="parts-video">
          {source && !sending ? (
            <video
              ref={player}
              className="video-player"
              controls
              src={source}
              onLoadedMetadata={(e) => {
                if (resumeAt.current) {
                  e.currentTarget.currentTime = resumeAt.current.at + 0.03;
                  stopAt.current = interval ? interval.end : null;
                  if (resumeAt.current.play) e.currentTarget.play().catch(() => {});
                  resumeAt.current = null;
                } else if (change && change.ready) {
                  e.currentTarget.currentTime = change.start + 0.03;
                }
              }}
              onTimeUpdate={(e) => {
                if (stopAt.current != null && e.currentTarget.currentTime >= stopAt.current) {
                  e.currentTarget.pause();
                  stopAt.current = null;
                }
              }}
              onSeeking={(e) => {
                // The owner moved on by hand: play on past the end of the part.
                if (stopAt.current != null && interval && (e.currentTarget.currentTime < interval.start - 0.5
                  || e.currentTarget.currentTime > stopAt.current)) stopAt.current = null;
              }}
            />
          ) : <div className="parts-novideo"><FormattedMessage id="parts.noVideo" /></div>}
          {!change && (
            <Button className="mark-button" onClick={markNow} disabled={!videoUrl || busy}>
              <FormattedMessage id="parts.markNow" />
            </Button>
          )}
        </div>
        <div className="sf-panel parts-side">{controls}</div>
      </div>

      <Typography.Paragraph type="secondary" className="parts-help">
        <FormattedMessage id={change ? 'parts.helpChange' : 'parts.help'} />
      </Typography.Paragraph>
      <div className="parts-grid">
        {parts.map((part, index) => (
          <button type="button" key={part.shot} className={`part${inside(part) ? ' selected' : ''}`} onClick={() => click(index)}
            aria-pressed={Boolean(inside(part))}>
            <span className="part-picture">
              <img alt="" loading="lazy" src={ApiRoutes.partFrame(run.id, part.shot, pictures)}
                onError={(e) => { e.currentTarget.style.visibility = 'hidden'; }}
                onLoad={(e) => { e.currentTarget.style.visibility = 'visible'; }} />
              <span className="shot-time">{`${clock(part.start)} - ${clock(part.end)}`}</span>
            </span>
            {KINDS.includes(part.kind) && <span className="part-kind"><FormattedMessage id={`parts.kind.${part.kind}`} /></span>}
            <span className="part-words">{part.spoken || t('parts.silent')}</span>
          </button>
        ))}
      </div>

      {!change && data.versions.length > 0 && (
        <div className="sf-panel">
          <div className="sf-panel-title"><FormattedMessage id="parts.versions" /></div>
          {data.versions.map((version) => (
            <div className="sf-copy-row" key={version.number}>
              <span className="sf-copy-text">
                {t('parts.version', { change: version.change, when: relativeTime(version.savedAt) })}
              </span>
              <Popconfirm title={t('parts.restoreConfirm')} disabled={busy || sending}
                onConfirm={() => send(`versions/${version.number}/restore`, undefined, 'parts.backDone')}>
                <Button size="small" icon={<RollbackOutlined />} disabled={busy || sending}>
                  <FormattedMessage id="parts.restore" />
                </Button>
              </Popconfirm>
            </div>
          ))}
        </div>
      )}
    </div>
  );
};

export default PartsPanel;
