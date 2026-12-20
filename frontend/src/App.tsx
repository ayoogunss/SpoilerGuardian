import AccountControls from './auth/AccountControls'
import { useRef } from 'react'
import Connection from './Connection'

const features = [
  { title: 'Discover shows', text: 'Find your next series or anime.',
    icon: 'M22 12a10 10 0 1 1-20 0 10 10 0 1 1 20 0ZM16 8l-2.6 5.4L8 16l2.6-5.4L16 8Z' },
  { title: 'Track episodes', text: 'Keep your place across seasons.',
    icon: 'M9 5h12M9 12h12M9 19h12M2 5l1.5 1.5L6 3.5M2 12l1.5 1.5L6 10.5M2 19l1.5 1.5L6 17.5' },
  { title: 'Join the conversation', text: 'Discuss the episodes you’ve seen.',
    icon: 'M21 11a9 8 0 0 1-9 8H8l-5 3 1.4-6.6A9 8 0 1 1 21 11ZM8 11h.1M12 11h.1M16 11h.1' },
]

export default function App() {
  const dialog = useRef<HTMLDialogElement>(null)
  return (
    <>
      <header>
        <div className="brand"><img width="34" height="38" src="/shield.svg" alt="" /><span>Spoiler<em>Guardian</em></span></div>
        <AccountControls />
      </header>
      <main>
        <section className="hero">
          <img className="banner" src="/split-banner.webp" width="2061" height="763" alt="A live-action TV hero at sunset faces an anime swordswoman against a pink skyline." fetchPriority="high" />
          <p className="label">Community preview</p>
          <h1>Your shows. <em>Your pace.</em></h1>
          <p className="intro">A community for TV and anime fans to talk about what they’ve watched without spoiling what’s next.</p>
          <button className="primary" onClick={() => dialog.current?.showModal()}>
            How it works <span aria-hidden="true">→</span>
          </button>
        </section>
        <ul aria-label="Planned features">
          {features.map(feature => (
            <li key={feature.title}>
              <svg width="29" height="29" viewBox="0 0 24 24" aria-hidden="true">
                <path d={feature.icon} />
              </svg>
              <div><h2>{feature.title}</h2><p>{feature.text}</p></div>
            </li>
          ))}
        </ul>
      </main>
      <footer><Connection /></footer>
      <dialog ref={dialog} aria-labelledby="example">
        <p className="label">Planned feature</p>
        <h2 id="example">Skipped an episode?</h2>
        <p>Imagine you’ve seen episodes 1, 2 and 4. A thread about episode 3 stays locked, even if you’ve already watched episode 4.</p>
        <p>Mark episode 3 as watched and its discussion unlocks. A thread that also mentions episode 5 stays protected.</p>
        <form method="dialog"><button className="primary">Got it</button></form>
      </dialog>
    </>
  )
}
