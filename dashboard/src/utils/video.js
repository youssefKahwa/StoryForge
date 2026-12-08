/**
 * An open video file cannot be replaced or deleted on Windows: every player of the page lets go of its file. Returns what
 * gives the players back theirs, except `own`, which its panel draws again itself.
 */
export const releaseVideos = (own) => {
  const released = [...document.querySelectorAll('video')].map((video) => {
    const src = video.getAttribute('src');
    video.pause();
    video.removeAttribute('src');
    video.load();
    return { video, src };
  });
  return () => released.filter(({ video, src }) => video !== own && src && !video.getAttribute('src'))
    .forEach(({ video, src }) => video.setAttribute('src', src));
};
