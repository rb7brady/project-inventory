# Front end

The screens, made with Angular. Node runs only inside Docker, so nothing needs installing on your
computer except Docker. Run these from the project's main folder:

| To                                   | Run                                    |
| ------------------------------------ | -------------------------------------- |
| Install the libraries                | `./scripts/frontend.sh npm ci`         |
| Work on it, at http://localhost:4200 | `./scripts/frontend.sh npm start`      |
| Test                                 | `./scripts/frontend.sh npm test`       |
| Format                               | `./scripts/frontend.sh npm run format` |
| Lint                                 | `./scripts/frontend.sh npm run lint`   |
| Build                                | `./scripts/frontend.sh npm run build`  |

`npm start` expects the back end to be running on this computer, on port 8080.
