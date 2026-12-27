import '@fontsource/barlow-condensed/latin-900-italic.css'
import { useState } from 'react'
import { createRoot } from 'react-dom/client'
import '../src/style.css'
import '../src/catalog/catalog.css'
import './demo.css'

const shows = [
  {
    title: 'Night Signals', genre: 'TV · Sci-fi mystery', art: 'desert',
    posts: [
      'Did anyone else hear the same three notes in the radio static and the opening theme?',
      'I counted six antennas in the wide shot. The map only shows five.',
      'The empty booth finally makes sense. That transmission was recorded yesterday.',
      'When Mira switched off the tower and the signal kept going, I got chills.',
    ],
  },
  {
    title: 'Ember Keep', genre: 'Anime · Fantasy', art: 'citadel',
    posts: [
      'That hand-painted skyline made me pause the opening. Which tower would you live in?',
      'The little fox keeps stealing keys. I think it knows where the library is.',
      'The ink on the map glows the same color as the fox’s footprints!',
      'Seeing the keep lift off the mountain was worth the wait.',
    ],
  },
]
const repo = 'https://github.com/ayoogunss/SpoilerGuardian'
const base = import.meta.env.BASE_URL

function Demo() {
  const [selected, select] = useState(0)
  const [history, setHistory] = useState(() => shows.map(() => [true, true, false, true]))
  const [opened, open] = useState<number | null>(null)
  const show = shows[selected]
  const watched = history[selected]
  const gap = watched.indexOf(false)
  const unlocked = gap < 0 ? watched.length : gap

  function toggle(index: number) {
    setHistory(history.map((row, i) => i === selected
      ? row.map((value, j) => j === index ? !value : value) : row))
    open(null)
  }

  return <>
    <header>
      <a className="brand" href="#"><img width="34" height="38" src={base + 'shield.svg'} alt="" /><span>Spoiler<em>Guardian</em></span></a>
      <a className="source" href={repo}>GitHub</a>
    </header>
    <main>
      <section className="hero">
        <img className="banner" src={base + 'split-banner.webp'} width="2061" height="763" alt="A TV hero and an anime swordswoman at sunset" fetchPriority="high" />
        <p className="label">Interactive demo</p>
        <h1>Your shows. <em>Your pace.</em></h1>
        <p className="intro">Join the conversation about episodes you’ve watched without spoiling what’s next.</p>
        <div className="hero-actions">
          <a className="primary" href="#episodes">Try spoiler protection</a>
          <a className="explain" href={repo + '/blob/main/docs/BENCHMARKS.md'}>View benchmarks</a>
        </div>
      </section>
      <section id="episodes" className="catalog" aria-labelledby="shows">
        <div className="catalog-bar">
          <h2 id="shows">Pick a <em>show</em></h2>
          <button className="reset" onClick={() => { setHistory(shows.map(() => [true,true,false,true])); open(null) }}>Reset demo</button>
        </div>
        <div className="posters">
          {shows.map((series, i) => <button key={series.title} className={'poster ' + series.art}
            aria-pressed={i === selected} onClick={() => { select(i); open(null) }}>
            <span><small>{series.genre}</small><strong>{series.title}</strong></span>
            <b aria-hidden="true">{selected === i ? '✓' : '+'}</b>
          </button>)}
        </div>
        <h3>{show.title} · Season 1</h3>
        <p className="hint" role="status">{unlocked === watched.length
          ? 'All discussions unlocked. Uncheck an episode to see how the shield works.'
          : 'Mark episode ' + (unlocked + 1) + ' as watched to unlock ' +
            (watched[unlocked + 1] ? 'its discussion and the following watched episodes.' : 'its discussion.')}</p>
        {show.posts.map((text, i) => <div className="episode" key={i}>
          <div className="row">
            <label><input type="checkbox" checked={watched[i]} onChange={() => toggle(i)} />Episode {i + 1}</label>
            {i < unlocked ? <button aria-expanded={opened === i} aria-controls={'post-' + i}
              onClick={() => open(opened === i ? null : i)}>{opened === i ? 'Close' : 'Discuss'}</button>
              : <span>Locked</span>}
          </div>
          <div id={'post-' + i} aria-live="polite">
            {opened === i && i < unlocked && <blockquote><strong>Sample discussion</strong>{text}</blockquote>}
          </div>
        </div>)}
        <p className="demo-info">This browser demo uses fictional shows and sample posts. Refresh to start over. Accounts and live conversations require the <a href={repo}>Spring Boot app</a>.</p>
      </section>
    </main>
  </>
}

createRoot(document.getElementById('root')!).render(<Demo />)
