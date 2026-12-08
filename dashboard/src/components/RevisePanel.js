import React, { useEffect, useState } from 'react';
import {
  Button, Card, Input, List, Popconfirm, Radio, Select, Space, Tag, Typography,
} from 'antd';
import { DeleteOutlined } from '@ant-design/icons';
import { FormattedMessage, useIntl } from 'react-intl';
import { useDispatch, useSelector } from 'react-redux';
import PartsPanel from './PartsPanel';
import useNotify from '../hooks/useNotify';
import {
  addRevision, applyRevisions, deleteRevision, fetchRevisions, fetchTimeline, selectParts, selectRevisions, selectTimeline,
} from '../store/revisions/revisionsSlice';

const STATUS_COLORS = {
  PENDING: 'blue', QUEUED: 'gold', APPLIED: 'green', FAILED: 'red', UNDONE: 'default',
};
const KIND_COLORS = {
  PART: 'purple', IMAGE: 'purple', NARRATION: 'cyan', MUSIC: 'magenta', PACKAGE: 'orange',
};
const KINDS = ['NARRATION', 'MUSIC', 'PACKAGE'];

/** Notes on a whole scene's narration, the music and the packaging, applied together. */
const NotesPanel = ({ run, timeline, busy }) => {
  const intl = useIntl();
  const message = useNotify();
  const dispatch = useDispatch();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const revisions = useSelector(selectRevisions(run.id));
  const [sceneId, setSceneId] = useState(null);
  const [kind, setKind] = useState('NARRATION');
  const [note, setNote] = useState('');
  const [packageTarget, setPackageTarget] = useState('title');
  const [applying, setApplying] = useState(false);
  const onFail = (error) => message.error(t('error.request', { message: error.message }));
  const pending = revisions.filter((r) => r.status === 'PENDING');
  const scene = timeline.scenes.find((s) => s.id === sceneId);

  const add = () => dispatch(addRevision({
    runId: run.id,
    revision: {
      kind, target: kind === 'PACKAGE' ? packageTarget : sceneId, atSec: kind !== 'PACKAGE' && scene ? scene.start : null, note,
    },
    onSuccess: () => {
      setNote('');
      message.success(t('revise.added'));
    },
    onFail,
  }));

  const apply = () => {
    setApplying(true);
    dispatch(applyRevisions({
      runId: run.id,
      onSuccess: () => {
        setApplying(false);
        message.success(t('revise.applied'));
      },
      onFail: (error) => {
        setApplying(false);
        onFail(error);
      },
    }));
  };

  return (
    <Card size="small" title={t('revise.otherTitle')}
      extra={pending.length > 0 && (
        <Popconfirm title={t('revise.applyConfirm')} onConfirm={apply} disabled={busy}>
          <Button type="primary" loading={applying} disabled={busy}>{t('revise.apply', { count: pending.length })}</Button>
        </Popconfirm>
      )}>
      <Space direction="vertical" className="full-width">
        <Typography.Text type="secondary"><FormattedMessage id="revise.otherHelp" /></Typography.Text>
        <Radio.Group value={kind} buttonStyle="solid" optionType="button"
          onChange={(e) => {
            setKind(e.target.value);
            setNote('');
          }}
          options={KINDS.map((value) => ({ value, label: t(`revise.kind.${value}`) }))} />
        {kind === 'PACKAGE' ? (
          <Select value={packageTarget} onChange={setPackageTarget} className="full-width"
            options={timeline.packageTargets.map((v) => ({ value: v, label: t(`revise.package.${v}`) }))} />
        ) : (
          <Select value={sceneId || undefined} onChange={setSceneId} className="full-width" placeholder={t('revise.scene')}
            options={timeline.scenes.map((s, i) => ({ value: s.id, label: `${i + 1}. ${s.narration}` }))} />
        )}
        {kind === 'NARRATION' && scene && (
          <Typography.Paragraph className="text-block" ellipsis={{ rows: 4, expandable: true }}>{scene.narration}</Typography.Paragraph>
        )}
        {kind === 'MUSIC' ? (
          <Select value={note || undefined} onChange={setNote} className="full-width" placeholder={t('revise.musicPlaceholder')}
            options={timeline.musicChoices.map((v) => ({ value: v, label: t(`revise.music.${v}`, { mood: v }) }))} />
        ) : (
          <Input.TextArea rows={3} value={note} onChange={(e) => setNote(e.target.value)} maxLength={2000}
            placeholder={t(`revise.placeholder.${kind}`)} />
        )}
        <Button onClick={add} disabled={!note || (kind !== 'PACKAGE' && !sceneId) || busy}>
          <FormattedMessage id="revise.add" />
        </Button>
        {revisions.length > 0 && (
          <List
            size="small"
            header={t('revise.listTitle', { count: revisions.length })}
            dataSource={[...revisions].reverse()}
            renderItem={(r) => (
              <List.Item actions={(r.status === 'PENDING' || r.status === 'FAILED') && r.kind !== 'PART' ? [
                <Button key="del" size="small" type="text" icon={<DeleteOutlined />}
                  onClick={() => dispatch(deleteRevision({ runId: run.id, id: r.id, onFail }))} />,
              ] : []}>
                <Space wrap>
                  <Tag color={KIND_COLORS[r.kind]}>{t(`revise.kind.${r.kind}`)}</Tag>
                  <Typography.Text>{r.note}</Typography.Text>
                  <Tag color={STATUS_COLORS[r.status]}>{t(`revise.status.${r.status}`)}</Tag>
                  {r.status === 'FAILED' && r.result && <Typography.Text type="danger">{r.result}</Typography.Text>}
                </Space>
              </List.Item>
            )}
          />
        )}
      </Space>
    </Card>
  );
};

const RevisePanel = ({ run, videoUrl, busy }) => {
  const dispatch = useDispatch();
  const timeline = useSelector(selectTimeline(run.id));
  const parts = useSelector(selectParts(run.id));

  useEffect(() => {
    dispatch(fetchTimeline({ runId: run.id, onFail: () => {} }));
    dispatch(fetchRevisions({ runId: run.id, onFail: () => {} }));
  }, [dispatch, run.id, run.status]);

  return (
    <Space direction="vertical" size="large" className="full-width">
      <PartsPanel run={run} videoUrl={videoUrl} busy={busy} />
      {/* A changed part is kept or undone before anything else changes. */}
      {timeline && !(parts && parts.change) && <NotesPanel run={run} timeline={timeline} busy={busy} />}
    </Space>
  );
};

export default RevisePanel;
