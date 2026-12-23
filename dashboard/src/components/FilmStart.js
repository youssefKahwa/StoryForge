import React, { useEffect, useState } from 'react';
import { navigate } from 'gatsby';
import { Alert, Button, Card, Col, Input, InputNumber, Row, Space, Spin, Typography } from 'antd';
import {
  CheckCircleFilled, CloseCircleFilled, EditOutlined, FolderOpenOutlined, QuestionCircleOutlined, ReloadOutlined,
} from '@ant-design/icons';
import { FormattedMessage, useIntl } from 'react-intl';
import { useDispatch } from 'react-redux';
import ApiRoutes from '../api/ApiRoutes';
import http from '../api/http';
import useNotify from '../hooks/useNotify';
import { createRun } from '../store/runs/runsSlice';
import { fetchPreferences } from '../store/settings/settingsSlice';

const OWN = 'own';

/** The film's file in library/films: found and safe, refused (with the reason), or not there (with the folder). */
const FilmFile = ({ film, files, checking, onCheck }) => {
  if (checking || !files) {
    return <Spin size="small" />;
  }
  const safe = files.files.filter((f) => f.safe);
  const refused = files.files.filter((f) => !f.safe);
  return (
    <Space direction="vertical" className="full-width">
      {safe.map((f) => (
        <Alert
          key={f.name}
          type="success"
          showIcon
          icon={<CheckCircleFilled />}
          message={<FormattedMessage id="start.file.safe" values={{ name: f.name }} />}
          description={<FormattedMessage id="start.file.safeHelp" />}
        />
      ))}
      {refused.map((f) => (
        <Alert
          key={f.name}
          type="error"
          showIcon
          icon={<CloseCircleFilled />}
          message={<FormattedMessage id="start.file.refused" values={{ name: f.name }} />}
          description={f.problem}
        />
      ))}
      {!safe.length && (
        <Alert
          type="info"
          showIcon
          icon={<FolderOpenOutlined />}
          message={<FormattedMessage id="start.file.none" values={{ film }} />}
          description={(
            <>
              <FormattedMessage id="start.file.noneHelp" />
              <div><Typography.Text code copyable>{files.folder}</Typography.Text></div>
            </>
          )}
        />
      )}
      <Button size="small" icon={<ReloadOutlined />} onClick={onCheck}><FormattedMessage id="start.file.check" /></Button>
    </Space>
  );
};

/**
 * The new video: 1. the film, 2. one of three big questions (or the owner's own), 3. the film file, then Start.
 * The question goes to the run as its angle; voice, publish slot and the rest come from Preferences.
 */
const FilmStart = () => {
  const intl = useIntl();
  const dispatch = useDispatch();
  const message = useNotify();
  const [film, setFilm] = useState('');
  const [asked, setAsked] = useState('');
  const [found, setFound] = useState(null);
  const [round, setRound] = useState(0);
  const [loading, setLoading] = useState(false);
  const [picked, setPicked] = useState(null);
  const [own, setOwn] = useState('');
  const [files, setFiles] = useState(null);
  const [checking, setChecking] = useState(false);
  const [minutes, setMinutes] = useState(12);
  const [starting, setStarting] = useState(false);

  useEffect(() => {
    dispatch(fetchPreferences({ onSuccess: (prefs) => prefs.defaultMinutes && setMinutes(prefs.defaultMinutes) }));
  }, [dispatch]);

  const onFail = (error) => message.error(intl.formatMessage({ id: 'error.request' }, { message: error.message }));

  const checkFile = async (title) => {
    setChecking(true);
    try {
      setFiles(await http.get(`${ApiRoutes.films()}?title=${encodeURIComponent(title)}`));
    } catch (e) {
      onFail(e);
    } finally {
      setChecking(false);
    }
  };

  const ask = async (next) => {
    const title = film.trim();
    if (!title) {
      return;
    }
    setLoading(true);
    if (!next) {
      setPicked(null);
      checkFile(title);
    }
    try {
      const shown = next && found ? found.questions.map((q) => q.question) : [];
      const answer = await http.post(ApiRoutes.questions(), { film: title, round: next ? round + 1 : 0, notThese: shown });
      setFound(answer);
      setAsked(title);
      setRound(next ? round + 1 : 0);
      if (picked !== OWN) {
        setPicked(null);
      }
    } catch (e) {
      onFail(e);
    } finally {
      setLoading(false);
    }
  };

  const angle = picked === OWN ? own.trim() : (found && picked !== null ? found.questions[picked].angle : '');
  const ready = asked && angle;

  const start = () => {
    setStarting(true);
    dispatch(createRun({
      body: { topicTitle: asked, angle, targetMinutes: minutes },
      onSuccess: (run) => navigate(`/run?id=${run.id}`),
      onFail: (e) => { setStarting(false); onFail(e); },
    }));
  };

  return (
    <Space direction="vertical" size={16} className="full-width">
      <Card title={<span><span className="sf-step-no">1</span><FormattedMessage id="start.film.title" /></span>}>
        <Space.Compact className="full-width">
          <Input
            size="large"
            value={film}
            maxLength={200}
            placeholder={intl.formatMessage({ id: 'start.film.placeholder' })}
            onChange={(e) => setFilm(e.target.value)}
            onPressEnter={() => ask(false)}
          />
          <Button size="large" type="primary" loading={loading && !found} disabled={!film.trim()} onClick={() => ask(false)}>
            <FormattedMessage id="start.film.ask" />
          </Button>
        </Space.Compact>
        <Typography.Paragraph type="secondary" className="sf-hint"><FormattedMessage id="start.film.help" /></Typography.Paragraph>
      </Card>

      {(found || loading) && (
        <Card title={<span><span className="sf-step-no">2</span><FormattedMessage id="start.question.title" /></span>}>
          {loading && <Spin />}
          {found && !loading && (
            <>
              {!found.known && (
                <Alert type="warning" showIcon className="sf-gap" message={<FormattedMessage id="start.question.unknown" values={{ film: asked }} />} />
              )}
              <Row gutter={[12, 12]}>
                {found.questions.map((q, i) => (
                  <Col xs={24} lg={8} key={q.question}>
                    <div
                      role="button"
                      tabIndex={0}
                      className={`sf-choice sf-question${picked === i ? ' selected' : ''}`}
                      onClick={() => setPicked(i)}
                      onKeyDown={(e) => e.key === 'Enter' && setPicked(i)}
                    >
                      <div>
                        <h3>{q.question}</h3>
                        <p>{q.wayIn}</p>
                        <p className="sf-question-why">{q.why}</p>
                      </div>
                    </div>
                  </Col>
                ))}
                <Col xs={24}>
                  <div
                    role="button"
                    tabIndex={0}
                    className={`sf-choice sf-question${picked === OWN ? ' selected' : ''}`}
                    onClick={() => setPicked(OWN)}
                    onKeyDown={(e) => e.key === 'Enter' && setPicked(OWN)}
                  >
                    <div className="sf-choice-icon"><EditOutlined /></div>
                    <div className="full-width">
                      <h3><FormattedMessage id="start.question.own" /></h3>
                      <Input.TextArea
                        rows={2}
                        maxLength={2000}
                        value={own}
                        placeholder={intl.formatMessage({ id: 'start.question.ownPlaceholder' })}
                        onFocus={() => setPicked(OWN)}
                        onChange={(e) => setOwn(e.target.value)}
                      />
                    </div>
                  </div>
                </Col>
              </Row>
              <Button className="sf-gap-top" icon={<ReloadOutlined />} onClick={() => ask(true)}>
                <FormattedMessage id="start.question.others" />
              </Button>
            </>
          )}
        </Card>
      )}

      {asked && (
        <Card title={<span><span className="sf-step-no">3</span><FormattedMessage id="start.file.title" /></span>}>
          <FilmFile film={asked} files={files} checking={checking} onCheck={() => checkFile(asked)} />
        </Card>
      )}

      {asked && (
        <Card>
          <Space wrap size={16} align="center">
            <span>
              <Typography.Text type="secondary"><FormattedMessage id="start.minutes" /></Typography.Text>
              {' '}
              <InputNumber min={10} max={15} value={minutes} onChange={(m) => setMinutes(m || 12)} />
            </span>
            <Button type="primary" size="large" loading={starting} disabled={!ready} onClick={start}>
              <FormattedMessage id="start.go" />
            </Button>
            {!ready && (
              <Typography.Text type="secondary"><QuestionCircleOutlined /> <FormattedMessage id="start.pickFirst" /></Typography.Text>
            )}
          </Space>
        </Card>
      )}
    </Space>
  );
};

export default FilmStart;
