import { bundle } from '@remotion/bundler';
import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

/**
 * Bundles the project for every script (render, still, ident, scenes). `@scenes` is the run's registry of the scenes
 * Claude wrote (SCENES_REGISTRY: <run>/assets/scenes/index.jsx), or the empty one; `@kit` is the channel's design kit
 * those scenes are built on. The scenes live in the run folder, so their imports (react, remotion) resolve from this
 * project's node_modules, and each registry gets its own webpack cache so one run's scenes never leak into another's.
 */
export const bundleProject = (here, registry = process.env.SCENES_REGISTRY) => {
  const own = registry && fs.existsSync(registry);
  const scenes = own ? path.resolve(registry) : path.join(here, 'src', 'scenes-empty.js');
  const stamp = own ? `${scenes}:${fs.statSync(scenes).mtimeMs}` : 'none';
  const key = crypto.createHash('sha1').update(stamp).digest('hex').slice(0, 10);
  return bundle({
    entryPoint: path.join(here, 'src', 'index.jsx'),
    webpackOverride: (config) => ({
      ...config,
      cache: config.cache && typeof config.cache === 'object'
        ? { ...config.cache, name: `${config.cache.name || 'remotion'}-scenes-${key}` } : config.cache,
      resolve: {
        ...config.resolve,
        alias: {
          ...(config.resolve && config.resolve.alias ? config.resolve.alias : {}),
          '@scenes': scenes,
          '@kit': path.join(here, 'src', 'kit', 'index.jsx'),
        },
        modules: [...(config.resolve && config.resolve.modules ? config.resolve.modules : ['node_modules']),
          path.join(here, 'node_modules')],
      },
    }),
  });
};
