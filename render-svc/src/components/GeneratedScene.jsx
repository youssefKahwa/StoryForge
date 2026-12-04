import React from 'react';
import { SCENES } from '@scenes';
import { KineticText } from './KineticText';

/** Shows the fallback instead of the scene if the scene throws while rendering, so one scene never fails a video. */
class Boundary extends React.Component {
  constructor(props) {
    super(props);
    this.state = { failed: false };
  }

  static getDerivedStateFromError() {
    return { failed: true };
  }

  componentDidCatch(error) {
    console.error(`Scene ${this.props.id} failed, showing its line instead: ${error && error.message}`);
  }

  render() {
    return this.state.failed ? this.props.fallback : this.props.children;
  }
}

/**
 * A short animated scene Claude wrote for a moment with no film footage (the run's assets/scenes, bundled as
 * `@scenes`), in the channel's design kit. Without it, or if it breaks, the narrator's line as kinetic text.
 */
export const GeneratedScene = ({ id, text, durationInFrames }) => {
  const Scene = SCENES[id];
  const fallback = <KineticText text={text || ''} durationInFrames={durationInFrames} />;
  if (!Scene) return fallback;
  return (
    <Boundary id={id} fallback={fallback}>
      <Scene durationInFrames={durationInFrames} />
    </Boundary>
  );
};

/** For the check render: the scene alone, no safety net, so its errors surface. */
export const SceneCheck = ({ id, durationInFrames }) => {
  const Scene = SCENES[id];
  if (!Scene) throw new Error(`Scene ${id} is not in the registry`);
  return (
    <div style={{ position: 'absolute', inset: 0, backgroundColor: '#1a2330' }}>
      <Scene durationInFrames={durationInFrames} />
    </div>
  );
};
