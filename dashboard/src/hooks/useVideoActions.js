import React from 'react';
import { App } from 'antd';
import {
  ClockCircleOutlined, DeleteOutlined, RollbackOutlined, YoutubeOutlined,
} from '@ant-design/icons';
import { useIntl } from 'react-intl';
import { useDispatch } from 'react-redux';
import useNotify from './useNotify';
import { deleteRuns, shelveRuns } from '../store/runs/runsSlice';
import { releaseVideos } from '../utils/video';

const ACTIVE = ['QUEUED', 'RUNNING'];

/** Put videos away for YouTube, take them back, delete them: the same for one card, a selection and the video's page. */
const useVideoActions = () => {
  const intl = useIntl();
  const t = (id, values) => intl.formatMessage({ id }, values);
  const dispatch = useDispatch();
  const notify = useNotify();
  const { modal } = App.useApp();
  const onFail = (error) => notify.error(t('error.request', { message: error.message }));

  const move = (runs, shelf, onDone) => dispatch(shelveRuns({
    ids: runs.map((run) => run.id),
    shelf,
    onSuccess: () => {
      notify.success(t(`shelf.moved.${shelf || 'STUDIO'}`, { count: runs.length }));
      if (onDone) onDone();
    },
    onFail,
  }));

  const remove = (runs, onDone) => modal.confirm({
    title: runs.length === 1 ? t('delete.title', { id: runs[0].id, title: runs[0].topicTitle })
      : t('delete.titleMany', { count: runs.length, ids: runs.map((run) => `#${run.id}`).join(', ') }),
    content: t(runs.some((run) => run.shelf) ? 'delete.textShelf' : 'delete.text', { count: runs.length }),
    okText: t('delete.ok'),
    okButtonProps: { danger: true },
    onOk: () => new Promise((resolve) => {
      const release = releaseVideos();
      dispatch(deleteRuns({
        ids: runs.map((run) => run.id),
        onSuccess: ({ deleted, problems }) => {
          resolve();
          if (problems.length) {
            release();
            notify.error(problems.map((p) => `#${p.id}: ${p.message}`).join(' '), 8);
          }
          if (deleted.length) {
            notify.success(t('delete.done', { count: deleted.length }));
            if (onDone) onDone(deleted);
          }
        },
        onFail: (error) => {
          resolve();
          release();
          onFail(error);
        },
      }));
    }),
  });

  /** Menu entries for one video. */
  const items = (run, { onMoved, onDeleted } = {}) => [
    run.shelf !== 'TO_PUBLISH' && {
      key: 'toPublish', icon: <ClockCircleOutlined />, label: t('shelf.move.TO_PUBLISH'), onClick: () => move([run], 'TO_PUBLISH', onMoved),
    },
    run.shelf !== 'PUBLISHED' && {
      key: 'published', icon: <YoutubeOutlined />, label: t('shelf.move.PUBLISHED'), onClick: () => move([run], 'PUBLISHED', onMoved),
    },
    run.shelf && {
      key: 'studio', icon: <RollbackOutlined />, label: t('shelf.move.STUDIO'), onClick: () => move([run], null, onMoved),
    },
    { type: 'divider', key: 'line' },
    {
      key: 'delete', icon: <DeleteOutlined />, label: t('delete.menu'), danger: true, disabled: ACTIVE.includes(run.status), onClick: () => remove([run], onDeleted),
    },
  ].filter(Boolean);

  return { move, remove, items };
};

export default useVideoActions;
