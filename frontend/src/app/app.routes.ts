import { Routes } from '@angular/router';
import { MessageView } from './message-view/message-view';
import { NoSelection } from './no-selection';

export const routes: Routes = [
  { path: '', component: NoSelection },
  { path: 'messages/:id', component: MessageView },
  { path: '**', redirectTo: '' },
];
